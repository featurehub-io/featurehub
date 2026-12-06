# JVM memory advisor

Reads the `/metrics` endpoint of FeatureHub servers (party-server, Management Repository, Dacha, Edge) over a period of
time, and recommends a container memory limit and heap settings for each, as a `JDK_JAVA_OPTIONS` line. It works for any
JVM exporting the Prometheus `simpleclient_hotspot` metrics.

It is meant for sizing from the top down: give a server more memory than it needs, let it run through real traffic,
measure it with this, then move it down to the smallest limit it reports. The
[Memory and heap sizing](https://docs.featurehub.io/featurehub/latest/metrics.html#_memory_and_heap_sizing) docs walk
through it, with an example.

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
`kubectl port-forward deploy/featurehub-edge 8702:8701`. The metrics port is `monitor.port`: the images and the Helm
chart default it to 8701 for every server (8279 for a Dacha image run on its own), but installs often change it, so
check your deployment's `monitor.port` or container ports. Without Python installed:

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
  `--duration 0` for a single reading. 30 minutes or more is better than the default for a quiet server: see the
  allocation rate below.
- `--json`: the results as JSON, for scripts.

## What it reports

| Figure | Where it comes from |
|---|---|
| data it keeps | the old generation after its last collection (`jvm_memory_pool_collection_used_bytes`), the peak over the run: what the service needs to hold whatever happens. The G1 collector updates this figure before it has reclaimed most of the old generation's garbage, so with G1 the lowest reading is used, and it may still be too high |
| memory outside the heap | the larger of the resident memory less the committed heap, and the JVM's non-heap memory + buffers + 256KB per thread + 32MB for the JVM itself |
| allocation rate | the young generation's allocations, averaged over the run. The JVM only counts them when it collects the young generation, so a run with no young collection can't measure it (the report shows `-` and says so, rather than 0), and one with only one or two gives a rough figure. The report shows how many young collections it comes from |
| current heap | the heap's starting size and maximum, and the percentages of the limit they are. With the Serial and Parallel collectors the reported maximum leaves out one of the young generation's two survivor spaces, so the advisor adds it back: otherwise the maximum reads less than the starting size, and a limit worked out from it comes out too small |
| paused | the share of the run spent in garbage collection pauses |

## How it decides

- **Heap maximum**: 4 times the data it keeps, but at least 128MB more than it. If the young generation would fill
  faster than every 2 seconds at the allocation rate, it gets more. If the service spent over 5% of the run paused for
  collection, half as much again.
- **Memory limit**: the heap maximum, plus a quarter more than the memory outside the heap, rounded up to 64MB. If the
  limit you gave is smaller, it says so and recommends this instead. If it is larger, the report also says it looks
  like you could use less memory, and gives this limit with the `JDK_JAVA_OPTIONS` for it: the least the server would
  run in.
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

The report ends with two choices: the options for the limit you gave, if you only want to change the heap settings,
and, when the server would run in less, the smallest limit with the options for it, if you want to change the memory
as well:

```text
   recommended: a heap of up to 160Mi in a 512Mi limit
     JDK_JAVA_OPTIONS="-XX:InitialRAMPercentage=7.0 -XX:MaxRAMPercentage=32.0"
   with the given data, it looks like you could use less memory, a 384Mi limit
     JDK_JAVA_OPTIONS="-XX:InitialRAMPercentage=9.0 -XX:MaxRAMPercentage=42.0"
```

The percentages are shares of the limit, so change the limit and the options together. FeatureHub images set their
heap defaults in `JDK_JAVA_OPTIONS`, so setting it on the container replaces the defaults without a new image:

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
