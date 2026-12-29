#!/usr/bin/env python3
"""一键 CI 出包：推送源码 -> 触发 GitHub Actions -> 下载 APK 与验证报告。

只依赖 Python 标准库，不需要本机安装 git / JDK / Android SDK / Gradle。

方案 A（Classic PAT，repo + workflow，自动建公开仓库）：
  GITHUB_TOKEN=<PAT> python3 OpenReader/tools/ci_build.py

方案 B（Fine-grained PAT，仅授权已有空仓库，Contents + Actions 读写）：
  GITHUB_TOKEN=<PAT> GITHUB_REPO=<owner>/<repo> python3 OpenReader/tools/ci_build.py
"""

import argparse
import base64
import datetime as dt
import json
import os
import shutil
import sys
import time
import urllib.error
import urllib.request
import zipfile
from pathlib import Path

API = "https://api.github.com"
ROOT = Path(__file__).resolve().parents[2]
PROJECT = ROOT / "OpenReader"
OUT_DIR = ROOT / "OpenReader-ci-output"
STATE = OUT_DIR / "state.json"
EXCLUDE_DIRS = {".git", "build", ".gradle", ".idea", "__pycache__"}
EXCLUDE_FILES = {".DS_Store", "local.properties"}


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


NO_REDIRECT = urllib.request.build_opener(NoRedirect)


class GitHubError(Exception):
    def __init__(self, info):
        self.info = info
        super().__init__(f"{info['method']} {info['path']} -> {info['status']}: {info['body']}")


def die(msg, code=1):
    print(f"[ERROR] {msg}", flush=True)
    sys.exit(code)


def api(method, path, body=None, expect=(200, 201, 202, 204), token=None):
    url = path if path.startswith("http") else API + path
    data = json.dumps(body).encode("utf-8") if body is not None else None
    headers = {
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "OpenReader-CI-Builder/1.0",
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if data is not None:
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    last_err = None
    for attempt in range(5):
        try:
            with urllib.request.urlopen(req, timeout=45) as resp:
                raw = resp.read()
                parsed = json.loads(raw.decode("utf-8")) if raw else None
                if resp.status not in expect:
                    die(f"{method} {path} 返回 {resp.status}: {str(parsed)[:600]}")
                return parsed
        except urllib.error.HTTPError as e:
            raw = e.read().decode("utf-8", "replace")
            err = GitHubError({"status": e.code, "method": method, "path": path, "body": raw[:800]})
            # 仅对 5xx/429 重试；4xx 属于确定性问题，直接抛出
            if e.code < 500 and e.code != 429:
                raise err
            last_err = err
        except (urllib.error.URLError, TimeoutError, ConnectionError, OSError) as e:
            last_err = e
        time.sleep(2 + attempt * 2)
    raise last_err if isinstance(last_err, Exception) else RuntimeError(f"{method} {path} failed")


def collect_files():
    files = []
    for dp, dns, fns in os.walk(PROJECT):
        dns[:] = [d for d in dns if d not in EXCLUDE_DIRS and not d.startswith(".gradle")]
        for fn in sorted(fns):
            if fn in EXCLUDE_FILES or fn.endswith(".iml"):
                continue
            p = Path(dp) / fn
            files.append((p.relative_to(PROJECT).as_posix(), p))
    return sorted(files)


def ensure_repo(token, owner_arg=None, repo_arg=None):
    """方案 B 直接校验已有仓库；方案 A 自动创建公开仓库。"""
    if owner_arg and repo_arg:
        repo = api("GET", f"/repos/{owner_arg}/{repo_arg}", token=token)
        print(f"[1/5] 使用已有仓库：{repo['full_name']}（方案 B）", flush=True)
        return repo["owner"]["login"], repo["name"], repo["default_branch"]
    user = api("GET", "/user", token=token)
    owner = user["login"]
    name = "OpenReader"
    print(f"[1/5] GitHub 账号：{owner}（方案 A）", flush=True)
    try:
        repo = api("POST", "/user/repos", {
            "name": name,
            "private": False,
            "auto_init": False,
            "description": "OpenReader - Kotlin + Jetpack Compose 开源安卓阅读/听书 App",
        }, token=token)
        print(f"[1/5] 已创建公开仓库：{repo['full_name']}", flush=True)
    except GitHubError as e:
        if e.info["status"] != 422:
            raise
        repo = api("GET", f"/repos/{owner}/{name}", token=token)
        print(f"[1/5] 复用已有仓库：{repo['full_name']}", flush=True)
    if repo.get("default_branch") != "main":
        api("PATCH", f"/repos/{owner}/{name}", {"default_branch": "main"}, token=token)
    return owner, name, "main"


def push_files(owner, repo_name, branch, token):
    files = collect_files()
    print(f"[2/5] 准备推送 {len(files)} 个文件（含 CI workflow）到 {branch}", flush=True)
    base = f"/repos/{owner}/{repo_name}"
    # 完全空的仓库不允许直接调用 /git/blobs、/git/commits（409），先用 Contents API 建立首个提交
    try:
        api("GET", f"{base}/git/ref/heads/{branch}", token=token)
    except GitHubError as e:
        if e.info["status"] not in (404, 409):
            raise
        api("PUT", f"{base}/contents/.gitkeep", {
            "message": "Initialize repository",
            "content": base64.b64encode(b"").decode("ascii"),
            "branch": branch,
        }, expect=(201,), token=token)
        print(f"[2/5] 已通过 Contents API 初始化 {branch} 分支", flush=True)
    tree = []
    for rel, path in files:
        content = base64.b64encode(path.read_bytes()).decode("ascii")
        blob = api("POST", f"{base}/git/blobs",
                   {"content": content, "encoding": "base64"}, token=token)
        mode = "100755" if rel == "gradlew" or rel.endswith(".sh") else "100644"
        tree.append({"path": rel, "mode": mode, "type": "blob", "sha": blob["sha"]})
    created = api("POST", f"{base}/git/trees", {"tree": tree}, token=token)
    parents = []
    try:
        ref = api("GET", f"{base}/git/ref/heads/{branch}", token=token)
        parents = [ref["object"]["sha"]]
    except GitHubError as e:
        if e.info["status"] not in (404, 409):
            raise
    commit = api("POST", f"{base}/git/commits", {
        "message": "Build OpenReader v0.2 via GitHub Actions",
        "tree": created["sha"],
        "parents": parents,
    }, token=token)
    if parents:
        api("PATCH", f"{base}/git/refs/heads/{branch}",
            {"sha": commit["sha"], "force": False}, token=token)
    else:
        api("POST", f"{base}/git/refs",
            {"ref": f"refs/heads/{branch}", "sha": commit["sha"]}, token=token)
    print(f"[2/5] 已推送 {branch} @ {commit['sha'][:10]}", flush=True)
    if branch not in ("main", "master"):
        api("POST", f"{base}/actions/workflows/android.yml/dispatches",
            {"ref": branch}, expect=(204,), token=token)
        print("[2/5] 已通过 workflow_dispatch 触发构建", flush=True)
    return dt.datetime.now(dt.timezone.utc)


def fetch_job_logs(base, job_id, token):
    """GitHub job logs 会 302 到 Azure 存储，跳转时不能携带 Authorization 头。"""
    headers = {
        "Authorization": f"Bearer {token}",
        "Accept": "application/vnd.github+json",
        "User-Agent": "OpenReader-CI-Builder/1.0",
    }
    req = urllib.request.Request(f"{API}{base}/actions/jobs/{job_id}/logs", headers=headers)
    loc = None
    try:
        resp = NO_REDIRECT.open(req, timeout=60)
        loc = resp.headers.get("Location")
        resp.close()
        if not loc:
            return resp.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        loc = e.headers.get("Location")
        if not loc:
            return e.read().decode("utf-8", "replace")
    with urllib.request.urlopen(urllib.request.Request(loc), timeout=120) as r:
        return r.read().decode("utf-8", "replace")


def poll_run(owner, repo_name, since, token, max_wait=35):
    """单次轮询（最长 max_wait 秒）：返回 (status, run_id)，status ∈ success/failed/pending。"""
    print("[3/5] 轮询 GitHub Actions 构建状态", flush=True)
    base = f"/repos/{owner}/{repo_name}"
    deadline = time.time() + max_wait
    run_id = None
    while True:
        runs = api("GET", f"{base}/actions/runs?per_page=10", token=token)
        candidates = []
        for r in runs.get("workflow_runs", []):
            created = dt.datetime.fromisoformat(r["created_at"].replace("Z", "+00:00"))
            if created >= since - dt.timedelta(seconds=10):
                candidates.append(r)
        if candidates:
            run = candidates[0]
            run_id = run["id"]
            status = run["status"]
            conclusion = run.get("conclusion")
            print(f"[3/5] run #{run_id} status={status} conclusion={conclusion}", flush=True)
            if status == "completed":
                if conclusion != "success":
                    print("[3/5] 构建失败，错误日志尾部：", flush=True)
                    jobs = api("GET", f"{base}/actions/runs/{run_id}/jobs", token=token)
                    for job in jobs.get("jobs", []):
                        if job.get("conclusion") != "success":
                            print(f"--- job: {job['name']} ({job['conclusion']}) ---", flush=True)
                            try:
                                log = fetch_job_logs(base, job["id"], token)
                                print("\n".join(log.splitlines()[-160:]), flush=True)
                            except Exception as ex:
                                print(f"无法读取日志：{ex}", flush=True)
                    return "failed", run_id
                return "success", run_id
        if time.time() >= deadline:
            return "pending", run_id
        time.sleep(8)


def wait_run(owner, repo_name, since, token, max_wait=2400):
    deadline = time.time() + max_wait
    while time.time() < deadline:
        status, run_id = poll_run(owner, repo_name, since, token, max_wait=min(35, max(1, deadline - time.time())))
        if status == "success":
            return run_id
        if status == "failed":
            die("CI 构建未成功，按上方日志修复后重跑")
    die(f"等待构建超时（{max_wait}s）")


def download_artifact(owner, repo_name, run_id, token):
    print("[4/5] 下载构建产物", flush=True)
    base = f"/repos/{owner}/{repo_name}"
    arts = api("GET", f"{base}/actions/runs/{run_id}/artifacts", token=token)
    items = arts.get("artifacts", [])
    if not items:
        die("未找到构建产物 artifact")
    art = next((a for a in items if "release" in a["name"].lower() and "apk" in a["name"].lower()),
               next((a for a in items if "apk" in a["name"].lower()), items[0]))
    # /actions/runs/{id}/artifacts 不返回 download_url，需用 /actions/artifacts/{id}/zip 换重定向
    dl_url = art.get("download_url") or f"{API}{base}/actions/artifacts/{art['id']}/zip"
    headers = {"User-Agent": "OpenReader-CI-Builder/1.0"}
    if dl_url.startswith(API):
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(dl_url, headers=headers)
    try:
        resp = NO_REDIRECT.open(req, timeout=120)
        loc = resp.headers.get("Location")
        resp.close()
    except urllib.error.HTTPError as e:
        loc = e.headers.get("Location")
    if not loc:
        die("无法获得 artifact 下载地址")
    if OUT_DIR.exists():
        shutil.rmtree(OUT_DIR)
    OUT_DIR.mkdir(parents=True)
    zip_path = OUT_DIR / "artifact.zip"
    with urllib.request.urlopen(urllib.request.Request(loc), timeout=180) as r, open(zip_path, "wb") as f:
        shutil.copyfileobj(r, f)
    with zipfile.ZipFile(zip_path) as z:
        z.extractall(OUT_DIR)
    zip_path.unlink()
    apk = next((p for p in OUT_DIR.rglob("*.apk")), None)
    verify = next((p for p in OUT_DIR.rglob("verification.txt")), None)
    if not apk:
        die("产物中未找到 APK")
    target = ROOT / ("OpenReader-release.apk" if "release" in art["name"].lower() else "OpenReader-debug.apk")
    shutil.copy2(apk, target)
    if verify:
        shutil.copy2(verify, ROOT / "OpenReader-verification.txt")
    print(f"[4/5] APK 已保存：{target}（{target.stat().st_size} bytes）", flush=True)
    return target, verify


def load_state():
    if STATE.is_file():
        return json.loads(STATE.read_text(encoding="utf-8"))
    return {}


def save_state(state):
    STATE.write_text(json.dumps(state), encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description="OpenReader CI 出包")
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPO", ""),
                        help="方案 B 的已有仓库，格式 owner/repo")
    parser.add_argument("--step", choices=["all", "push", "wait", "download"], default="all",
                        help="分步执行：push 推送代码 / wait 轮询一次 / download 下载产物（默认 all）")
    parser.add_argument("--wait-seconds", type=int, default=35, help="wait 步骤单次最长等待秒数")
    args = parser.parse_args()
    token = os.environ.get("GITHUB_TOKEN", "").strip()
    if not token:
        die("缺少 GITHUB_TOKEN 环境变量：方案 A 用 Classic PAT（repo + workflow），方案 B 用 Fine-grained PAT（Contents + Actions 读写）", code=3)
    if not (PROJECT / ".github/workflows/android.yml").is_file():
        die(f"未找到 CI 工作流：{PROJECT / '.github/workflows/android.yml'}")
    owner_arg = repo_arg = None
    if args.repo:
        parts = args.repo.split("/")
        if len(parts) != 2 or not all(parts):
            die("GITHUB_REPO 格式应为 owner/repo")
        owner_arg, repo_arg = parts
    if args.step == "push":
        owner, repo_name, branch = ensure_repo(token, owner_arg, repo_arg)
        since = push_files(owner, repo_name, branch, token)
        save_state({"owner": owner, "repo": repo_name, "branch": branch, "since": since.isoformat()})
        print("STEP_PUSH_OK", flush=True)
        return
    if args.step == "wait":
        state = load_state()
        if not state.get("since"):
            die("缺少推送状态，先执行 --step push")
        since = dt.datetime.fromisoformat(state["since"])
        status, run_id = poll_run(state["owner"], state["repo"], since, token, max_wait=args.wait_seconds)
        if run_id:
            state["run_id"] = run_id
            save_state(state)
        print(f"STEP_WAIT_{status.upper()}", flush=True)
        sys.exit(0 if status == "success" else (2 if status == "pending" else 1))
    if args.step == "download":
        state = load_state()
        if not state.get("run_id"):
            die("缺少 run_id，先执行 --step wait 直到构建完成")
        apk, verify = download_artifact(state["owner"], state["repo"], state["run_id"], token)
        print("[5/5] CI 出包完成", flush=True)
        return
    owner, repo_name, branch = ensure_repo(token, owner_arg, repo_arg)
    since = push_files(owner, repo_name, branch, token)
    run_id = wait_run(owner, repo_name, since, token)
    apk, verify = download_artifact(owner, repo_name, run_id, token)
    print("[5/5] CI 出包完成", flush=True)
    if verify:
        print("--- 云端 aapt / apksigner 验证报告 ---", flush=True)
        print(verify.read_text(encoding="utf-8", errors="replace")[:12000], flush=True)


if __name__ == "__main__":
    try:
        main()
    except GitHubError as e:
        die(str(e.info), code=2)
