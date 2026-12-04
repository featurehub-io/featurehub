# JVM memory advisor

Reads the `/metrics` endpoint of FeatureHub servers (party-server, Management Repository, Dacha, Edge) over a period of
time, and recommends a container memory limit and heap settings for each, as a `JDK_JAVA_OPTIONS` line. It works for any
JVM exporting the Prometheus `simpleclient_hotspot` metrics.

It needs Python 3.8 or later and nothing else.

```sh
# a single server, read every 30 seconds for 10 minutes
python3 jvm_memory_advisor.py --limit 1Gi http://localhost:8701/metrics

# several, named, over a busy hour
python3 jvm_memory_advisor.py --duration 1h --limit 768Mi --limit edge=1Gi \
  mr=http://localhost:8701/metrics edge=http://localhost:8702/metrics

# a saved copy of /metrics (a single reading, so no rates)
python3 jvm_memory_advisor.py --limit 512Mi saved-dacha.prom
```

In Kubernetes, port-forward to each pod's metrics port first, for example
`kubectl port-forward deploy/featurehub-edge 8702:8701`. Without Python installed:

```sh
docker run --rm -it --network host -v "$PWD":/advisor:ro python:3-alpine \
  python /advisor/jvm_memory_advisor.py --limit 1Gi http://localhost:8701/metrics
```

## Options

- `--limit [NAME=]SIZE`: the container's memory limit (`768Mi`, `1Gi`, `512m`), for every source or for the one named.
  Without it, the limit is worked out from the heap maximum and `--image-max-pct` (default 75, the FeatureHub image
  default). Give the limit if you know it. A source is named by `NAME=`, or else by its host and port (or file name);
  two sources with the same name become `NAME`, `NAME-2` and so on.
- `--duration` (default `10m`) and `--interval` (default `30s`): how long to read the endpoints for and how often. Use
  `--duration 0` for a single reading.
- `--json`: the results as JSON, for scripts.

## What it reports

| Figure | Where it comes from |
|---|---|
| data it keeps | the old generation after its last collection (`jvm_memory_pool_collection_used_bytes`), the peak over the run: what the service needs to hold whatever happens. The G1 collector updates this figure before it has reclaimed most of the old generation's garbage, so with G1 the lowest reading is used, and it may still be too high |
| memory outside the heap | the larger of the resident memory less the committed heap, and the JVM's non-heap memory + buffers + 256KB per thread + 32MB for the JVM itself |
| allocation rate | the young generation's allocations, averaged over the run |
| paused | the share of the run spent in garbage collection pauses |

## How it decides

- **Heap maximum**: 4 times the data it keeps, but at least 128MB more than it. If the young generation would fill
  faster than every 2 seconds at the allocation rate, it gets more. If the service spent over 5% of the run paused for
  collection, half as much again.
- **Memory limit**: the heap maximum, plus a quarter more than the memory outside the heap, rounded up to 64MB. If the
  limit you gave is smaller, it says so and recommends this instead.
- **`MaxRAMPercentage`**: the heap maximum as a share of the limit.
- **`InitialRAMPercentage`**: twice the data it keeps, at least 5%. The JVM commits the heap at its starting size and
  rarely gives heap memory back, so a high starting point makes the container look full whatever the service is doing.

It warns when:

- the service has been running for less than an hour;
- the old generation has not been collected yet, so the data it keeps can only be estimated, and too high;
- the data it keeps rose throughout the run, which is either a leak or a cache still filling;
- resident memory came within 10% of the limit;
- collection pauses took more than 5% of the time;
- the heap maximum is larger than the limit, which means the JVM isn't running under that limit.

It can only size for what it sees, so run it across your busiest time of day and after the service has been up for a
while.

## Using the result

FeatureHub images set their heap defaults in `JDK_JAVA_OPTIONS`, so setting it on the container replaces the defaults
without a new image:

```yaml
env:
  - name: JDK_JAVA_OPTIONS
    value: "-XX:InitialRAMPercentage=6.0 -XX:MaxRAMPercentage=16.0"
```

If you already set `JDK_JAVA_OPTIONS` for something else, add the heap settings to it: your value replaces all of the
image's.

## Tests

```sh
python3 -m unittest test_jvm_memory_advisor
```
