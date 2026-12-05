#!/usr/bin/env python3
"""
Reads the Prometheus /metrics endpoint of a FeatureHub server (or any JVM exporting the Prometheus simpleclient_hotspot
metrics) over a period of time and recommends a container memory limit and heap settings for it, as a line of
JDK_JAVA_OPTIONS.

  python3 jvm_memory_advisor.py http://localhost:8701/metrics
  python3 jvm_memory_advisor.py --limit 1Gi --duration 30m mr=http://mr:8701/metrics edge=http://edge:8701/metrics
  python3 jvm_memory_advisor.py --limit edge=1Gi --limit 768Mi saved-edge.prom ...

Only the Python 3 standard library is used. See README.md next to this file for what the numbers mean.
"""

import argparse
import json
import math
import re
import sys
import time
import urllib.request
from dataclasses import dataclass, field
from pathlib import Path
from typing import Dict, List, Optional, Tuple

MiB = 1024 * 1024

# the Java default MaxRAMPercentage of FeatureHub images, used to work out the container limit when it is not given
DEFAULT_IMAGE_MAX_PCT = 75.0

# the heap pools of each collector, as the JVM names them
OLD_POOLS = {"Tenured Gen", "G1 Old Gen", "PS Old Gen", "ZGC Old Generation"}
SINGLE_HEAP_POOLS = {"ZHeap", "Shenandoah"}  # collectors with one pool for the whole heap
EDEN_POOLS = {"Eden Space", "G1 Eden Space", "PS Eden Space", "ZGC Young Generation"}
# the Serial and Parallel collectors keep two survivor spaces, and the heap's reported maximum leaves one of them out
SURVIVOR_POOLS = {"Survivor Space", "PS Survivor Space"}
TWO_SURVIVOR_COLLECTORS = {"Serial", "Parallel"}

# the collector each set of GC names belongs to
COLLECTORS = [
  ({"Copy", "MarkSweepCompact"}, "Serial"),
  ({"G1 Young Generation", "G1 Old Generation", "G1 Concurrent GC"}, "G1"),
  ({"PS Scavenge", "PS MarkSweep"}, "Parallel"),
  ({"ZGC Minor Cycles", "ZGC Major Cycles", "ZGC Minor Pauses", "ZGC Major Pauses", "ZGC Cycles", "ZGC Pauses"}, "ZGC"),
  ({"Shenandoah Cycles", "Shenandoah Pauses"}, "Shenandoah"),
]
OLD_COLLECTIONS = {"MarkSweepCompact", "G1 Old Generation", "G1 Concurrent GC", "PS MarkSweep", "ZGC Major Cycles",
                   "ZGC Cycles", "Shenandoah Cycles"}
# these report the time a concurrent collection ran alongside the application, not time the application was paused
CONCURRENT_COLLECTIONS = {"G1 Concurrent GC", "ZGC Minor Cycles", "ZGC Major Cycles", "ZGC Cycles", "Shenandoah Cycles"}

# what a thread stack actually takes once touched (the reserved 1MB is mostly never used)
THREAD_STACK_RESIDENT = 256 * 1024
# the JVM's own malloc arenas, GC structures and native libraries, not visible in any metric
JVM_NATIVE_ALLOWANCE = 32 * MiB
# headroom on top of the measured memory outside the heap
OUTSIDE_HEAP_SAFETY = 1.25


# ---------------------------------------------------------------------------------------------------------------- parse

_LINE = re.compile(r'^([a-zA-Z_:][a-zA-Z0-9_:]*)(?:\{(.*)\})?\s+(\S+)(?:\s+\S+)?$')
_LABEL = re.compile(r'([a-zA-Z_][a-zA-Z0-9_]*)="((?:[^"\\]|\\.)*)"')


class Metrics:
  """One read of a /metrics endpoint."""

  def __init__(self, text: str, when: Optional[float]):
    self.when = when
    self.values: Dict[str, List[Tuple[Dict[str, str], float]]] = {}
    for line in text.splitlines():
      if not line or line.startswith("#"):
        continue
      m = _LINE.match(line.strip())
      if not m:
        continue
      try:
        value = float(m.group(3))
      except ValueError:
        continue
      labels = dict(_LABEL.findall(m.group(2) or ""))
      self.values.setdefault(m.group(1), []).append((labels, value))

  def get(self, name: str, **labels) -> Optional[float]:
    for found, value in self.values.get(name, []):
      if all(found.get(k) == v for k, v in labels.items()):
        return value
    return None

  def by_label(self, name: str, label: str) -> Dict[str, float]:
    return {found[label]: value for found, value in self.values.get(name, []) if label in found}


# ---------------------------------------------------------------------------------------------------------------- sample

@dataclass
class Sample:
  when: Optional[float]  # None for a saved file
  rss: Optional[float]
  heap_used: Optional[float]
  heap_committed: Optional[float]
  heap_max: Optional[float]
  heap_init: Optional[float]
  survivor_max: Optional[float]  # one survivor space's maximum, for Serial and Parallel
  nonheap_committed: Optional[float]
  buffers: float
  old_after_gc: Optional[float]  # None until the old generation has been collected
  old_used: Optional[float]
  allocated: Optional[float]
  threads: Optional[float]
  gc_counts: Dict[str, float]
  gc_seconds: Dict[str, float]
  start_time: Optional[float]
  jvm_version: Optional[str]

  @staticmethod
  def of(m: Metrics) -> "Sample":
    collection_used = m.by_label("jvm_memory_pool_collection_used_bytes", "pool")
    pool_used = m.by_label("jvm_memory_pool_bytes_used", "pool")
    old_names = [p for p in collection_used if p in OLD_POOLS] or [p for p in collection_used if p in SINGLE_HEAP_POOLS]
    old_after = collection_used[old_names[0]] if old_names else None
    gc_counts = m.by_label("jvm_gc_collection_seconds_count", "gc")
    old_collected = any(gc_counts.get(g, 0) > 0 for g in OLD_COLLECTIONS) or bool(
      [p for p in old_names if p in SINGLE_HEAP_POOLS])
    allocated = [v for p, v in m.by_label("jvm_memory_pool_allocated_bytes_total", "pool").items() if p in EDEN_POOLS]
    info = [labels for labels, _ in m.values.get("jvm_info", [])]
    survivors = [v for p, v in m.by_label("jvm_memory_pool_bytes_max", "pool").items() if p in SURVIVOR_POOLS and v > 0]
    return Sample(
      when=m.when,
      rss=m.get("process_resident_memory_bytes"),
      heap_used=m.get("jvm_memory_bytes_used", area="heap"),
      heap_committed=m.get("jvm_memory_bytes_committed", area="heap"),
      heap_max=m.get("jvm_memory_bytes_max", area="heap"),
      heap_init=m.get("jvm_memory_bytes_init", area="heap"),
      survivor_max=survivors[0] if survivors else None,
      nonheap_committed=m.get("jvm_memory_bytes_committed", area="nonheap"),
      buffers=sum(m.by_label("jvm_buffer_pool_used_bytes", "pool").values()),
      old_after_gc=old_after if (old_after and old_collected) else None,
      old_used=sum(v for p, v in pool_used.items() if p in old_names) if old_names else None,
      allocated=sum(allocated) if allocated else None,
      threads=m.get("jvm_threads_current"),
      gc_counts=gc_counts,
      gc_seconds=m.by_label("jvm_gc_collection_seconds_sum", "gc"),
      start_time=m.get("process_start_time_seconds"),
      jvm_version=info[0].get("version") if info else None,
    )

  def outside_heap(self) -> Optional[float]:
    """Memory the process uses that is not the heap. The larger of what the resident memory says (which undercounts
    while heap pages have not been touched yet) and what the JVM reports (which misses its own native memory)."""
    measured = self.nonheap_committed + self.buffers + (self.threads or 0) * THREAD_STACK_RESIDENT \
      + JVM_NATIVE_ALLOWANCE if self.nonheap_committed is not None else None
    resident = self.rss - self.heap_committed if self.rss is not None and self.heap_committed is not None else None
    candidates = [c for c in (measured, resident) if c is not None]
    return max(candidates) if candidates else None


# ---------------------------------------------------------------------------------------------------------------- read

@dataclass
class Source:
  name: str
  location: str
  limit: Optional[float] = None
  samples: List[Sample] = field(default_factory=list)
  errors: List[str] = field(default_factory=list)

  @property
  def is_file(self) -> bool:
    return not re.match(r'^https?://', self.location)

  def read(self, timeout: float) -> None:
    try:
      if self.is_file:
        path = Path(self.location)
        # when it was saved is not known (copying a file changes its time), so nothing time based is worked out
        text, when = path.read_text(), None
      else:
        with urllib.request.urlopen(self.location, timeout=timeout) as response:
          text, when = response.read().decode("utf-8", "replace"), time.time()
      sample = Sample.of(Metrics(text, when))
      if sample.heap_max is None:
        self.errors.append(f"{self.location}: no JVM memory metrics (jvm_memory_bytes_*) found")
      else:
        self.samples.append(sample)
    except Exception as e:  # keep sampling the others, and this one again next time
      self.errors.append(f"{self.location}: {e}")


# ---------------------------------------------------------------------------------------------------------------- analyse

def round_up(value: float, to: float) -> float:
  return math.ceil(value / to) * to


def pct(value: float, of: float) -> float:
  return round(value / of * 100, 1)


@dataclass
class Advice:
  name: str
  location: str
  samples: int
  window_seconds: float
  uptime_seconds: Optional[float]
  jvm_version: Optional[str]
  collector: str
  limit: Optional[float]
  limit_inferred: bool
  current_initial_pct: Optional[float]
  current_max_pct: Optional[float]
  rss_peak: Optional[float]
  heap_used_peak: Optional[float]
  heap_max: float
  heap_init: Optional[float]
  live: Optional[float]
  live_is_upper_bound: bool
  outside_heap: Optional[float]
  alloc_rate: Optional[float]
  gc_pause_fraction: Optional[float]
  old_collections: int
  young_collections: int
  young_collections_in_window: Optional[int]
  threads_peak: Optional[float]
  heap_target: Optional[float] = None
  required_limit: Optional[float] = None
  recommended_limit: Optional[float] = None
  initial_pct: Optional[float] = None
  max_pct: Optional[float] = None
  jdk_java_options: Optional[str] = None
  # the least memory it would run in, and the options for that limit, when that is less than the limit it has
  smallest_limit: Optional[float] = None
  smallest_jdk_java_options: Optional[str] = None
  warnings: List[str] = field(default_factory=list)
  notes: List[str] = field(default_factory=list)


def collector_of(gc_names) -> str:
  for names, collector in COLLECTORS:
    if names & set(gc_names):
      return collector
  return ", ".join(sorted(gc_names)) or "unknown"


def analyse(source: Source, image_max_pct: float) -> Advice:
  s = source.samples
  restarted = []
  starts = {x.start_time for x in s if x.start_time is not None}
  if len(starts) > 1:
    # readings from two processes can't be compared, so only the last process's are used
    current = s[-1].start_time
    restarted.append(f"it restarted during the run, so only the {sum(1 for x in s if x.start_time == current)} "
                     f"readings since then are used. Check whether it was killed for running out of memory "
                     f"(kubectl describe pod, or docker inspect)")
    s = [x for x in s if x.start_time == current]
  first, last = s[0], s[-1]
  window = (last.when - first.when) if last.when is not None else 0
  collector = collector_of(last.gc_counts.keys())

  # what MaxRAMPercentage gave the heap. With Serial and Parallel the reported maximum leaves out one of the two
  # survivor spaces, so it is a little less, and less than the heap's starting size when that is close to the maximum
  heap_max = last.heap_max
  if collector in TWO_SURVIVOR_COLLECTORS and last.survivor_max:
    heap_max += last.survivor_max

  limit, inferred = source.limit, False
  if limit is None:
    limit, inferred = heap_max / (image_max_pct / 100), True

  lives = [x.old_after_gc for x in s if x.old_after_gc]
  live_upper_bound = not lives
  if lives and collector == "G1":
    # G1 updates the old generation's figure after young and mixed collections and at the end of marking, before most
    # of its garbage is reclaimed, so every reading overstates what it keeps: the lowest is the closest
    live = min(lives)
  else:
    live = max(lives) if lives else min((x.heap_used for x in s if x.heap_used), default=None)

  outsides = [o for o in (x.outside_heap() for x in s) if o is not None]
  young_in_window = None
  if window > 0:
    young_in_window = int(sum(v - first.gc_counts.get(g, 0) for g, v in last.gc_counts.items()
                              if g not in OLD_COLLECTIONS))
  # the allocated total only moves when the young generation is collected, so it is averaged over the window, and
  # can't be measured at all if there was no young collection in it
  alloc_rate = None
  if window > 0 and young_in_window and first.allocated is not None and last.allocated is not None \
      and last.allocated >= first.allocated:
    alloc_rate = (last.allocated - first.allocated) / window

  pause_fraction = None
  if window > 0:
    paused = sum(v - first.gc_seconds.get(g, 0) for g, v in last.gc_seconds.items() if g not in CONCURRENT_COLLECTIONS)
    pause_fraction = max(paused, 0) / window
  elif last.start_time and last.when and last.when > last.start_time:
    paused = sum(v for g, v in last.gc_seconds.items() if g not in CONCURRENT_COLLECTIONS)
    pause_fraction = paused / (last.when - last.start_time)

  advice = Advice(
    name=source.name, location=source.location, samples=len(s), window_seconds=window,
    uptime_seconds=(last.when - last.start_time) if last.start_time and last.when else None,
    jvm_version=last.jvm_version, collector=collector,
    limit=limit, limit_inferred=inferred,
    current_initial_pct=pct(last.heap_init, limit) if last.heap_init else None,
    current_max_pct=pct(heap_max, limit),
    rss_peak=max((x.rss for x in s if x.rss is not None), default=None),
    heap_used_peak=max((x.heap_used for x in s if x.heap_used is not None), default=None),
    heap_max=heap_max, heap_init=last.heap_init, live=live, live_is_upper_bound=live_upper_bound,
    outside_heap=max(outsides) if outsides else None,
    alloc_rate=alloc_rate,
    gc_pause_fraction=pause_fraction,
    old_collections=int(sum(v for g, v in last.gc_counts.items() if g in OLD_COLLECTIONS)),
    young_collections=int(sum(v for g, v in last.gc_counts.items() if g not in OLD_COLLECTIONS)),
    young_collections_in_window=young_in_window,
    threads_peak=max((x.threads for x in s if x.threads is not None), default=None),
  )
  advice.warnings.extend(restarted)
  recommend(advice, lives)
  return advice


def recommend(a: Advice, lives: List[float]) -> None:
  w, n = a.warnings, a.notes

  if a.limit and a.heap_max > a.limit:
    w.append(f"its heap maximum ({mib(a.heap_max)}) is larger than the {mib(a.limit)} limit, so the JVM is not running "
             f"under that limit: check --limit, and that the service runs in a container with a memory limit. The "
             f"recommendation assumes the limit is right")
  if a.uptime_seconds is not None and a.uptime_seconds < 3600:
    w.append(f"it has only been running {fmt_duration(a.uptime_seconds)}: measure it again once it has run through a "
             f"busy period, as the numbers are likely to grow")
  if a.live_is_upper_bound:
    w.append("its old generation has not been collected yet, so the data it keeps is taken as the smallest heap in use "
             "seen, which also counts garbage: the recommendation is larger than it needs to be")
  if a.samples == 1:
    n.append("this is a single reading: run it against the endpoint with --duration over a busy period to see peaks, "
             "the allocation rate and time spent collecting")
  if a.young_collections_in_window == 0:
    n.append("there was no young collection during the run, so the allocation rate could not be measured: the JVM "
             "only counts allocations when it collects the young generation. Run it for longer, through a busy period")
  elif a.young_collections_in_window is not None and a.young_collections_in_window < 3:
    n.append(f"the allocation rate comes from only {a.young_collections_in_window} young "
             f"collection{'s' if a.young_collections_in_window > 1 else ''} during the run, so it is rough: run it "
             f"for longer to settle it")
  if len(lives) >= 3 and lives[-1] > lives[0] * 1.2 and all(b >= x for x, b in zip(lives, lives[1:])):
    w.append(f"the data it keeps grew from {mib(lives[0])} to {mib(lives[-1])} over the window, and never fell: "
             f"if that continues it is a leak, or a cache still filling")
  if a.rss_peak and a.limit and a.rss_peak > a.limit * 0.9:
    w.append(f"its resident memory peaked at {mib(a.rss_peak)}, {pct(a.rss_peak, a.limit)}% of the {mib(a.limit)} "
             f"limit: it is at risk of being killed for running out of memory")
  if a.gc_pause_fraction is not None and a.gc_pause_fraction > 0.05:
    w.append(f"it spent {a.gc_pause_fraction * 100:.1f}% of the time paused for garbage collection: its heap is too "
             f"small for what it does")
  if a.collector == "G1" and not a.live_is_upper_bound:
    n.append("the G1 collector reports the old generation before most of its garbage is reclaimed, so the data it keeps "
             "is the lowest reading seen and may still be too high. A reading taken just after a full collection "
             "(jcmd <pid> GC.run) is exact")
  if a.collector == "Serial":
    n.append("the JVM chose the Serial collector, which it does with fewer than 2 CPUs or under 1792MB of memory. "
             "It is efficient for small heaps but pauses the service for every collection")

  if a.live is None or a.outside_heap is None:
    w.append("the metrics have no heap or resident memory figures, so no recommendation can be made")
    return

  # room for 3x the data it keeps to be garbage between old collections, and at least 128MB beyond it. On top of the
  # data it keeps, a young generation (a third of the heap, so 2 seconds of allocation is a third of 6) that fills no
  # faster than every 2 seconds at the allocation rate
  target = max(4 * a.live, a.live + 128 * MiB, a.live + 6 * (a.alloc_rate or 0))
  if a.gc_pause_fraction is not None and a.gc_pause_fraction > 0.05:
    target *= 1.5
  a.heap_target = round_up(target, 16 * MiB)
  a.required_limit = round_up(a.heap_target + a.outside_heap * OUTSIDE_HEAP_SAFETY, 64 * MiB)

  limit = a.limit
  if a.required_limit > limit:
    w.append(f"{mib(limit)} is too small: it needs at least {mib(a.required_limit)}")
    limit = a.recommended_limit = a.required_limit

  a.initial_pct, a.max_pct = percentages(a, limit)
  a.jdk_java_options = options(a.initial_pct, a.max_pct)
  if a.required_limit < limit:
    # measured in a generous limit, this is what to move down to: the heap it needs and room for the rest
    a.smallest_limit = a.required_limit
    a.smallest_jdk_java_options = options(*percentages(a, a.required_limit))
  safe = (limit - a.outside_heap * OUTSIDE_HEAP_SAFETY) / limit * 100
  if safe > a.max_pct + 5:
    n.append(f"MaxRAMPercentage can go up to {math.floor(safe)}% in {mib(limit)} if it needs more heap later, "
             f"leaving room for the memory outside the heap")


def percentages(a: Advice, limit: float) -> Tuple[float, float]:
  max_pct = min(math.ceil(a.heap_target / limit * 100), 90)
  # start the heap big enough for the data it keeps twice over, so it does not grow through startup
  initial_pct = min(max(math.ceil(2 * a.live / limit * 100), 5), max_pct)
  return initial_pct, max_pct


def options(initial_pct: float, max_pct: float) -> str:
  return f"-XX:InitialRAMPercentage={initial_pct:.1f} -XX:MaxRAMPercentage={max_pct:.1f}"


# ---------------------------------------------------------------------------------------------------------------- output

def mib(value: Optional[float]) -> str:
  return "-" if value is None else f"{value / MiB:.0f}Mi"


def fmt_duration(seconds: float) -> str:
  if seconds < 120:
    return f"{seconds:.0f}s"
  if seconds < 7200:
    return f"{seconds / 60:.0f} minutes"
  if seconds < 172800:
    return f"{seconds / 3600:.1f} hours"
  return f"{seconds / 86400:.1f} days"


def print_report(advice: List[Advice], out=sys.stdout) -> None:
  for a in advice:
    p = lambda *x: print(*x, file=out)
    p(f"== {a.name}  ({a.location})")
    p((f"   {a.samples} readings over {fmt_duration(a.window_seconds)}" if a.samples > 1 else "   a single reading")
      + (f", running for {fmt_duration(a.uptime_seconds)}" if a.uptime_seconds is not None else "")
      + f", {a.collector} collector" + (f", Java {a.jvm_version}" if a.jvm_version else ""))
    p("")
    limit = mib(a.limit) + (f" (worked out from the heap maximum, assuming MaxRAMPercentage={DEFAULT_IMAGE_MAX_PCT:g};"
                            f" give --limit to be sure)" if a.limit_inferred else "")
    rows = [
      ("memory limit", limit),
      ("current heap", f"starts at {mib(a.heap_init)}, maximum {mib(a.heap_max)}" + (
        f" (about InitialRAMPercentage={a.current_initial_pct} MaxRAMPercentage={a.current_max_pct})"
        if a.heap_max <= a.limit else "")),
      ("resident memory, peak", mib(a.rss_peak)),
      ("heap in use, peak", mib(a.heap_used_peak)),
      ("data it keeps" + (" (upper bound)" if a.live_is_upper_bound else ""), mib(a.live)
       + "  (the old generation after collection)"),
      ("memory outside the heap", mib(a.outside_heap) + "  (classes, compiled code, threads, buffers, the JVM itself)"),
      ("allocation rate, average", ("-" if a.alloc_rate is None else f"{a.alloc_rate / MiB:.2f}Mi/s") + (
        "" if a.young_collections_in_window is None
        else f"  (from {a.young_collections_in_window} young collections during the run)")),
      ("collections", f"{a.young_collections} young, {a.old_collections} old"
       + ("" if a.gc_pause_fraction is None else f", paused {a.gc_pause_fraction * 100:.2f}% of the time")),
      ("threads, peak", "-" if a.threads_peak is None else f"{a.threads_peak:.0f}"),
    ]
    width = max(len(r[0]) for r in rows)
    for label, value in rows:
      p(f"   {label.ljust(width)}  {value}")
    p("")
    if a.jdk_java_options:
      limit = a.recommended_limit or a.limit
      p(f"   recommended: a heap of up to {mib(a.heap_target)} in a {mib(limit)} limit"
        + (" (raise the limit)" if a.recommended_limit else ""))
      p(f"     JDK_JAVA_OPTIONS=\"{a.jdk_java_options}\"")
      if a.smallest_limit:
        p(f"   with the given data, it looks like you could use less memory, a {mib(a.smallest_limit)} limit")
        p(f"     JDK_JAVA_OPTIONS=\"{a.smallest_jdk_java_options}\"")
      p("")
    for warning in a.warnings:
      p(f"   WARNING: {warning}")
    for note in a.notes:
      p(f"   note: {note}")
    p("")


# ---------------------------------------------------------------------------------------------------------------- main

def parse_size(text: str) -> float:
  m = re.fullmatch(r'\s*([0-9.]+)\s*([kKmMgG]i?)?[bB]?\s*', text)
  if not m:
    raise argparse.ArgumentTypeError(f"not a memory size: {text} (e.g. 768Mi, 1Gi, 512m)")
  power = {"k": 1, "m": 2, "g": 3}.get((m.group(2) or " ")[0].lower(), 0)
  try:
    size = float(m.group(1)) * 1024 ** power
  except ValueError:
    size = 0
  if size <= 0:
    raise argparse.ArgumentTypeError(f"not a memory size: {text} (e.g. 768Mi, 1Gi, 512m)")
  return size


def parse_duration(text: str) -> float:
  m = re.fullmatch(r'\s*([0-9.]+)\s*([smh]?)\s*', text)
  if not m:
    raise argparse.ArgumentTypeError(f"not a duration: {text} (e.g. 30s, 15m, 2h)")
  try:
    return float(m.group(1)) * {"": 1, "s": 1, "m": 60, "h": 3600}[m.group(2)]
  except ValueError:
    raise argparse.ArgumentTypeError(f"not a duration: {text} (e.g. 30s, 15m, 2h)")


def positive_duration(text: str) -> float:
  seconds = parse_duration(text)
  if seconds <= 0:
    raise argparse.ArgumentTypeError(f"must be more than 0: {text}")
  return seconds


def size_or_exit(text: str, option: str) -> float:
  try:
    return parse_size(text)
  except argparse.ArgumentTypeError as e:
    raise SystemExit(f"{option}: {e}")


def parse_sources(locations: List[str], limits: List[str]) -> List[Source]:
  sources = []
  for i, location in enumerate(locations):
    name, _, rest = location.partition("=")
    if not rest or "/" in name or ":" in name:
      name, rest = None, location
    sources.append(Source(name=name or (Path(rest).stem if not re.match(r'^https?://', rest) else
                                        re.sub(r'^https?://', "", rest).split("/")[0]) or f"source-{i + 1}",
                          location=rest))
  # two sources with the same name (the same host:port, or the same file name) are told apart by a number
  taken = set()
  for s in sources:
    base, n = s.name, 1
    while s.name in taken:
      n += 1
      s.name = f"{base}-{n}"
    taken.add(s.name)
  by_name = {s.name: s for s in sources}
  for limit in limits:
    name, _, size = limit.rpartition("=")
    if name:
      if name not in by_name:
        raise SystemExit(f"--limit {limit}: there is no source called {name} (have: {', '.join(by_name)})")
      by_name[name].limit = size_or_exit(size, f"--limit {limit}")
    else:
      for s in sources:
        s.limit = s.limit or size_or_exit(size, f"--limit {limit}")
  return sources


def main(argv=None) -> int:
  parser = argparse.ArgumentParser(
    description="Recommend container memory and heap settings (JDK_JAVA_OPTIONS) for JVM services from their "
                "Prometheus /metrics endpoints.",
    epilog="Run it across a busy period: it can only size for what it sees.")
  parser.add_argument("sources", nargs="+", metavar="[NAME=]SOURCE",
                      help="a /metrics URL, or a file holding a saved copy (read once)")
  parser.add_argument("--limit", action="append", default=[], metavar="[NAME=]SIZE",
                      help="the container memory limit (768Mi, 1Gi, 512m), for every source or for the one named. "
                           "Without it, it is worked out from the heap maximum")
  parser.add_argument("--image-max-pct", type=float, default=DEFAULT_IMAGE_MAX_PCT, metavar="PCT",
                      help=f"the MaxRAMPercentage the services run with, to work out a limit not given "
                           f"(default {DEFAULT_IMAGE_MAX_PCT:g}, the FeatureHub image default)")
  parser.add_argument("--duration", type=parse_duration, default=parse_duration("10m"),
                      help="how long to read the endpoints for (default 10m; 0 for a single reading)")
  parser.add_argument("--interval", type=positive_duration, default=parse_duration("30s"),
                      help="how often to read them (default 30s)")
  parser.add_argument("--timeout", type=positive_duration, default=parse_duration("10s"), help=argparse.SUPPRESS)
  parser.add_argument("--json", action="store_true", help="print the results as JSON")
  args = parser.parse_args(argv)

  sources = parse_sources(args.sources, args.limit)
  deadline = time.time() + args.duration
  reads = 0
  while True:
    reads += 1
    for s in sources:
      if not (s.is_file and reads > 1):
        s.read(args.timeout)
    remaining = deadline - time.time()
    if remaining <= 0 or all(s.is_file for s in sources):
      break
    progress = ", ".join(f"{s.name} {mib(s.samples[-1].rss) if s.samples else '(failed)'}" for s in sources)
    print(f"read {reads}: {progress} ({fmt_duration(remaining)} to go)", file=sys.stderr)
    time.sleep(min(args.interval, remaining))

  advice = [analyse(s, args.image_max_pct) for s in sources if s.samples]
  for s in sources:
    for error in dict.fromkeys(s.errors):  # each distinct error once
      print(f"{s.name}: {error}", file=sys.stderr)
  if args.json:
    json.dump([a.__dict__ for a in advice], sys.stdout, indent=2)
    print()
  else:
    print_report(advice)
  return 0 if len(advice) == len(sources) else 1


if __name__ == "__main__":
  sys.exit(main())
