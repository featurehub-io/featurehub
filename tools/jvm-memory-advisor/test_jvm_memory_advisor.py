"""Run with: python3 -m unittest test_jvm_memory_advisor (from this directory)."""

import io
import unittest

import jvm_memory_advisor as advisor
from jvm_memory_advisor import MiB, Metrics, Sample, Source

# trimmed from a slice-edge /metrics in a 1Gi container, InitialRAMPercentage=10 MaxRAMPercentage=40, Serial collector
EDGE = """
# HELP jvm_memory_bytes_used Used bytes of a given JVM memory area.
# TYPE jvm_memory_bytes_used gauge
jvm_memory_bytes_used{area="heap",} 5.5574528E7
jvm_memory_bytes_used{area="nonheap",} 9.9614720E7
jvm_memory_bytes_committed{area="heap",} 1.09051904E8
jvm_memory_bytes_committed{area="nonheap",} 1.04857600E8
jvm_memory_bytes_max{area="heap",} 4.15236096E8
jvm_memory_bytes_init{area="heap",} 1.09051904E8
jvm_memory_pool_bytes_used{pool="Tenured Gen",} 3.1457280E7
jvm_memory_pool_collection_used_bytes{pool="Tenured Gen",} %(old)s
jvm_memory_pool_collection_used_bytes{pool="Eden Space",} 0.0
jvm_memory_pool_allocated_bytes_total{pool="Eden Space",} %(allocated)s
jvm_buffer_pool_used_bytes{pool="direct",} 1609365.0
jvm_buffer_pool_used_bytes{pool="mapped",} 0.0
jvm_threads_current 261.0
jvm_gc_collection_seconds_count{gc="Copy",} 26.0
jvm_gc_collection_seconds_sum{gc="Copy",} %(young_seconds)s
jvm_gc_collection_seconds_count{gc="MarkSweepCompact",} %(full)s
jvm_gc_collection_seconds_sum{gc="MarkSweepCompact",} 0.124
jvm_info{runtime="OpenJDK Runtime Environment",vendor="Eclipse Adoptium",version="25.0.5.1+2-LTS",} 1.0
process_resident_memory_bytes 3.00941312E8
process_start_time_seconds %(start)s
"""


def edge(when, old=2.8E7, allocated=7.0E8, young_seconds=0.126, full=3.0, start=1000.0):
  return Sample.of(Metrics(EDGE % dict(old=old, allocated=allocated, young_seconds=young_seconds, full=full,
                                       start=start), when))


def source(*samples, limit=1024 * MiB):
  s = Source(name="edge", location="http://edge:8701/metrics", limit=limit)
  s.samples.extend(samples)
  return s


class ParseTest(unittest.TestCase):
  def test_reads_the_memory_figures_with_the_trailing_comma_label_style(self):
    s = edge(5000)
    self.assertEqual(s.heap_max, 4.15236096E8)
    self.assertEqual(s.old_after_gc, 2.8E7)
    self.assertEqual(s.threads, 261)
    self.assertEqual(s.jvm_version, "25.0.5.1+2-LTS")
    self.assertEqual(advisor.collector_of(s.gc_counts), "Serial")

  def test_the_old_generation_is_not_counted_until_it_has_been_collected(self):
    self.assertIsNone(edge(5000, full=0.0).old_after_gc)

  def test_sizes(self):
    self.assertEqual(advisor.parse_size("768Mi"), 768 * MiB)
    self.assertEqual(advisor.parse_size("1Gi"), 1024 * MiB)
    self.assertEqual(advisor.parse_size("512m"), 512 * MiB)
    self.assertEqual(advisor.parse_duration("15m"), 900)

  def test_names_and_limits_for_each_source(self):
    sources = advisor.parse_sources(["edge=http://edge:8701/metrics", "http://mr:8701/metrics"],
                                    ["edge=1Gi", "768Mi"])
    self.assertEqual([(s.name, s.limit) for s in sources], [("edge", 1024 * MiB), ("mr:8701", 768 * MiB)])

  def test_a_mistyped_limit_is_a_message_not_a_traceback(self):
    with self.assertRaises(SystemExit) as e:
      advisor.parse_sources(["http://mr:8701/metrics"], ["1G8"])
    self.assertIn("not a memory size: 1G8", str(e.exception))


class AdviceTest(unittest.TestCase):
  def test_a_quiet_service_in_a_large_limit_gets_a_small_heap(self):
    a = advisor.analyse(source(edge(5000), edge(5600, allocated=7.6E8)), 75)
    self.assertEqual(a.heap_target, 160 * MiB)  # 27MB kept + 128MB, rounded up
    self.assertEqual(a.jdk_java_options, "-XX:InitialRAMPercentage=6.0 -XX:MaxRAMPercentage=16.0")
    self.assertIsNone(a.recommended_limit)
    self.assertFalse(any("WARNING" in w for w in a.warnings))
    self.assertAlmostEqual(a.alloc_rate, 1.0E5)  # 60MB over 600 seconds

  def test_a_limit_too_small_is_raised(self):
    a = advisor.analyse(source(edge(5000), limit=256 * MiB), 75)
    self.assertTrue(a.recommended_limit > 256 * MiB)
    self.assertTrue(any("too small" in w for w in a.warnings))
    self.assertTrue(any("larger than the 256Mi limit" in w for w in a.warnings))

  def test_a_heap_spending_too_long_collecting_gets_more_room(self):
    quiet = advisor.analyse(source(edge(5000), edge(5600)), 75)
    busy = advisor.analyse(source(edge(5000), edge(5600, young_seconds=60.0)), 75)
    self.assertTrue(busy.heap_target > quiet.heap_target)
    self.assertTrue(any("paused for garbage collection" in w for w in busy.warnings))

  def test_steadily_growing_kept_data_is_reported(self):
    a = advisor.analyse(source(edge(5000, old=2.8E7), edge(5300, old=3.2E7), edge(5600, old=4.0E7)), 75)
    self.assertTrue(any("never fell" in w for w in a.warnings))

  def test_without_a_limit_it_is_worked_out_from_the_heap_maximum(self):
    a = advisor.analyse(source(edge(5000), limit=None), 40)
    self.assertTrue(a.limit_inferred)
    self.assertAlmostEqual(a.limit / MiB, 990, delta=1)

  def test_a_service_started_recently_is_flagged(self):
    a = advisor.analyse(source(edge(1600)), 75)
    self.assertTrue(any("only been running" in w for w in a.warnings))

  def test_readings_from_before_a_restart_are_left_out(self):
    a = advisor.analyse(source(edge(5000, old=3.0E8), edge(5300, start=5200.0), edge(5600, start=5200.0)), 75)
    self.assertEqual(a.samples, 2)
    self.assertEqual(a.live, 2.8E7)  # not the 300MB the earlier process had
    self.assertTrue(any("restarted during the run" in w for w in a.warnings))


class ReportTest(unittest.TestCase):
  def render(self, *samples):
    out = io.StringIO()
    advisor.print_report([advisor.analyse(source(*samples), 75)], out)
    return out.getvalue()

  def test_the_header_has_the_uptime_collector_and_java_version_however_many_readings(self):
    for report in (self.render(edge(5000)), self.render(edge(5000), edge(5600))):
      header = report.splitlines()[1]
      self.assertIn("running for ", header)
      self.assertIn("Serial collector", header)
      self.assertIn("Java 25.0.5.1+2-LTS", header)
    self.assertIn("2 readings over 10 minutes", self.render(edge(5000), edge(5600)))

  def test_the_report_ends_with_the_options_to_set(self):
    report = self.render(edge(5000), edge(5600))
    self.assertIn('JDK_JAVA_OPTIONS="-XX:InitialRAMPercentage=6.0 -XX:MaxRAMPercentage=16.0"', report)
    self.assertIn("in a 1024Mi limit", report)


if __name__ == "__main__":
  unittest.main()
