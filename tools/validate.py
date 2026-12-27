#!/usr/bin/env python3
"""OpenReader 静态校验（无需 JDK）：
1) XML 可解析；2) Kotlin 去掉注释/字符串后括号配平；3) package 与目录一致；
4) 粗查 import 的 com.openreader.app.* 符号是否有同名顶层声明；5) 统计行数。
"""
import os
import re
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def strip_kotlin(src: str) -> str:
    """去掉注释和字符串/字符字面量，保留换行以维持行号。"""
    out = []
    i, n = 0, len(src)
    while i < n:
        c = src[i]
        nxt = src[i + 1] if i + 1 < n else ''
        if c == '/' and nxt == '/':
            j = src.find('\n', i)
            if j == -1:
                j = n
            out.append(' ' * (j - i))
            i = j
        elif c == '/' and nxt == '*':
            depth = 1
            j = i + 2
            while j < n and depth > 0:
                if src.startswith('/*', j):
                    depth += 1
                    j += 2
                elif src.startswith('*/', j):
                    depth -= 1
                    j += 2
                else:
                    j += 1
            out.append(''.join('\n' if ch == '\n' else ' ' for ch in src[i:j]))
            i = j
        elif src.startswith('"""', i):
            j = src.find('"""', i + 3)
            j = n if j == -1 else j + 3
            out.append(''.join('\n' if ch == '\n' else ' ' for ch in src[i:j]))
            i = j
        elif c == '"':
            j = i + 1
            while j < n:
                if src[j] == '\\':
                    j += 2
                    continue
                if src[j] == '"':
                    j += 1
                    break
                if src[j] == '\n':
                    break
                j += 1
            out.append(' ' * (j - i))
            i = j
        elif c == "'":
            j = i + 1
            while j < n:
                if src[j] == '\\':
                    j += 2
                    continue
                if src[j] == "'":
                    j += 1
                    break
                if src[j] == '\n':
                    break
                j += 1
            out.append(' ' * (j - i))
            i = j
        else:
            out.append(c)
            i += 1
    return ''.join(out)


def balanced(code: str, path: str) -> list:
    errors = []
    stack = []
    pairs = {')': '(', ']': '[', '}': '{'}
    line = 1
    for ch in code:
        if ch == '\n':
            line += 1
        elif ch in '([{':
            stack.append((ch, line))
        elif ch in ')]}':
            if not stack or stack[-1][0] != pairs[ch]:
                top = stack[-1] if stack else None
                errors.append(f"{path}:{line} 多余的 {ch}（栈顶 {top}）")
            else:
                stack.pop()
    for ch, ln in stack:
        errors.append(f"{path}:{ln} 未闭合的 {ch}")
    return errors


TOP_DECL = re.compile(r'^(?:@\w+(?:\([^)]*\))?\s+)*(?:public |internal |private |abstract |open |sealed |data |enum |annotation |value |inline |operator |infix |suspend |override |companion |const |lateinit |final )*'
                      r'(class|interface|object|fun|val|var|typealias)\s+(?:<[^>]*>\s*)?(?:[A-Za-z_][\w<>, ?]*\.)?([A-Za-z_]\w*)', re.M)


def main():
    errors = []
    kt_files = []
    xml_files = []
    for dirpath, dirnames, filenames in os.walk(ROOT):
        dirnames[:] = [d for d in dirnames if d not in ('build', '.gradle', '.idea', '.git')]
        for f in filenames:
            p = os.path.join(dirpath, f)
            if f.endswith('.kt'):
                kt_files.append(p)
            elif f.endswith('.xml'):
                xml_files.append(p)
    for p in xml_files:
        try:
            ET.parse(p)
        except Exception as e:
            errors.append(f"XML 解析失败 {p}: {e}")
    declared = {}
    for p in sorted(kt_files):
        src = open(p, encoding='utf-8').read()
        code = strip_kotlin(src)
        rel = os.path.relpath(p, os.path.join(ROOT, 'app', 'src'))
        for e in balanced(code, rel):
            errors.append(e)
        # package 校验（main 源码集）
        if rel.startswith('main/java/'):
            expected = os.path.dirname(rel[len('main/java/'):]).replace(os.sep, '.')
            m = re.search(r'^\s*package\s+([\w.]+)', code, re.M)
            if not m:
                errors.append(f"{rel}: 缺少 package 声明")
            elif m.group(1) != expected:
                errors.append(f"{rel}: package {m.group(1)} 与目录 {expected} 不一致")
        # 顶层声明（粗粒度）
        for m in TOP_DECL.finditer(code):
            kind, name = m.group(1), m.group(2)
            if name in ('class', 'interface', 'object', 'fun', 'val', 'var'):
                continue
            declared.setdefault(name, []).append(rel)
    # 粗查跨包 import 的符号
    for p in sorted(kt_files):
        src = open(p, encoding='utf-8').read()
        code = strip_kotlin(src)
        rel = os.path.relpath(p, os.path.join(ROOT, 'app', 'src'))
        for m in re.finditer(r'^\s*import\s+(com\.openreader\.app\.[\w.]+)(?:\s+as\s+(\w+))?', code, re.M):
            fq = m.group(1)
            if fq.endswith('.*'):
                continue
            simple = m.group(2) or fq.split('.')[-1]
            if simple in declared or simple[0].islower():
                continue
            if fq.split('.')[-1] in ('R', 'BuildConfig'):
                continue
            errors.append(f"{rel}: import {fq} 未找到同名顶层声明")
    total_lines = 0
    for p in sorted(kt_files):
        n = len(open(p, encoding='utf-8').read().splitlines())
        total_lines += n
    print(f"Kotlin 文件: {len(kt_files)}，总行数: {total_lines}；XML 文件: {len(xml_files)}")
    if errors:
        print(f"发现 {len(errors)} 个问题:")
        for e in errors:
            print("  -", e)
        sys.exit(1)
    print("静态校验通过：0 问题")


if __name__ == '__main__':
    main()
