---
type: none
---
The test of the `grizzly_worker_threads` gauge sends its requests over HTTP/1.1, so it counts only those requests, and
if the gauge doesn't return to zero it says what each worker thread is still doing.
