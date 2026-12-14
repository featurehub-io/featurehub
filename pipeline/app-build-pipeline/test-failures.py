#!/usr/bin/env python3
"""
Prints the tests that failed in this build, from the surefire reports, as the last thing in the build log.

GitHub keeps only about 62,000 characters of a Cloud Build log: the start and the end. Surefire reports a failure in
the middle of the build, so it is usually lost, and only "There are test failures" in the failing module survives at
the end. This puts each failed test, its message and the top of its stack trace where GitHub keeps it.

Usage: test-failures.py <directory to search for target/surefire-reports>
"""
import glob
import os
import sys
import xml.etree.ElementTree as ET

MAX_TOTAL = 25_000  # characters, well inside what GitHub keeps of the end of the log
MAX_MESSAGE = 1_500
MAX_TRACE_LINES = 20


def failures(root_dir):
    pattern = os.path.join(root_dir, "**", "target", "surefire-reports", "TEST-*.xml")
    for report in sorted(glob.glob(pattern, recursive=True)):
        module = os.path.relpath(report, root_dir).split(os.sep + "target" + os.sep)[0]
        try:
            suite = ET.parse(report).getroot()
        except ET.ParseError as e:
            yield module, os.path.basename(report), "unreadable report", str(e), ""
            continue

        for case in suite.iter("testcase"):
            for problem in list(case.findall("failure")) + list(case.findall("error")):
                test = (case.get("classname") or suite.get("name") or "?") + " > " + (case.get("name") or "?")
                kind = problem.get("type") or problem.tag
                message = (problem.get("message") or "").strip()
                trace = (problem.text or "").strip()
                yield module, test, kind, message, trace


def main():
    root_dir = sys.argv[1] if len(sys.argv) > 1 else "."
    found = list(failures(root_dir))

    print("=" * 100)
    if not found:
        print("No failed tests found in the surefire reports: the build failed somewhere else, see above.")
        print("=" * 100)
        return

    print(f"FAILED TESTS: {len(found)}")
    print("=" * 100)

    written = 0
    for index, (module, test, kind, message, trace) in enumerate(found):
        if len(message) > MAX_MESSAGE:
            message = message[:MAX_MESSAGE] + " ..."
        trace_lines = trace.splitlines()
        # the trace starts with the exception and its message again: keep only the frames (and causes) after it
        first_frame = next((i for i, line in enumerate(trace_lines)
                            if line.lstrip().startswith(("at ", "Caused by:"))), len(trace_lines))
        if message and message.splitlines()[0].strip() in "\n".join(trace_lines[:first_frame]):
            trace_lines = trace_lines[first_frame:]
        if len(trace_lines) > MAX_TRACE_LINES:
            trace_lines = trace_lines[:MAX_TRACE_LINES] + ["\t..."]

        block = "\n".join([f"--- {module}: {test}", f"{kind}: {message}"] + trace_lines) + "\n"
        if written + len(block) > MAX_TOTAL:
            print(f"... and {len(found) - index} more failed tests, not shown")
            break
        print(block)
        written += len(block)

    print("=" * 100)


if __name__ == "__main__":
    main()
