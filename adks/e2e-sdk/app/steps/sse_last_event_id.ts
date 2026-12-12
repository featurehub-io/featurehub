import {After, Before, Then, When} from '@cucumber/cucumber';
import {expect} from 'chai';
import axios from 'axios';
import waitForExpect from 'wait-for-expect';
import {Readable} from 'stream';
import {SdkWorld} from '../support/world';
import {logger} from '../support/logging';
import {BackendDiscovery} from '../support/discovery';

/** one server sent event as the SDK would see it */
interface SseEvent {
  event: string;
  id?: string;
  data: string;
}

/**
 * A raw SSE connection to Edge, so the test controls exactly what is sent (sdk_version, Last-Event-ID) rather than
 * relying on what an SDK chooses to send. Events are collected as they arrive until it is closed.
 */
class SseConnection {
  public readonly events: Array<SseEvent> = [];
  public ended = false;
  private readonly controller = new AbortController();
  private buffer = '';

  constructor(public readonly url: string) {}

  /**
   * Connects and waits for the response headers. The caller keeps the connection before awaiting this, so a step that
   * times out while Edge has not answered still leaves something for the After hook to close.
   */
  async connect(lastEventId?: string): Promise<void> {
    const url = this.url;
    const headers: Record<string, string> = {'Accept': 'text/event-stream'};
    if (lastEventId) {
      headers['Last-Event-ID'] = lastEventId;
    }

    const response = await axios.get(url, {
      headers,
      responseType: 'stream',
      signal: this.controller.signal,
      validateStatus: () => true,
    });

    logger.info(`sse ${url} (last-event-id ${lastEventId}) -> ${response.status}`);
    const stream = response.data as Readable;

    // closed while Edge was still answering: the scenario has moved on, so drop the stream rather than keep it open
    if (this.controller.signal.aborted) {
      stream.destroy();
      throw new Error(`the SSE connection to ${url} was closed while it was connecting`);
    }

    if (response.status !== 200) {
      stream.destroy();
      expect(response.status, `the SSE connection to ${url} failed`).to.eq(200);
    }

    stream.on('data', (chunk: Buffer) => this.received(chunk.toString('utf8')));
    stream.on('end', () => this.ended = true);
    stream.on('error', () => this.ended = true);
  }

  private received(text: string) {
    this.buffer += text.replace(/\r\n/g, '\n');

    let end: number;
    while ((end = this.buffer.indexOf('\n\n')) >= 0) {
      const block = this.buffer.substring(0, end);
      this.buffer = this.buffer.substring(end + 2);

      const event: SseEvent = {event: 'message', data: ''};
      const data: Array<string> = [];
      for (const line of block.split('\n')) {
        const colon = line.indexOf(':');
        if (colon === 0) continue; // a comment
        const field = colon < 0 ? line : line.substring(0, colon);
        const value = colon < 0 ? '' : line.substring(colon + 1).replace(/^ /, '');
        if (field === 'event') event.event = value;
        else if (field === 'id') event.id = value;
        else if (field === 'data') data.push(value);
      }
      event.data = data.join('\n');

      logger.info(`sse ${this.url} event ${event.event} id ${event.id} data ${event.data}`);
      this.events.push(event);
    }
  }

  /** the events carrying features: the full set (features) or a single change (feature) */
  featureEvents(): Array<SseEvent> {
    return this.events.filter(e => e.event === 'features' || e.event === 'feature');
  }

  close() {
    this.controller.abort();
  }
}

/**
 * what the scenario carries between steps: the open connection, the id of the last full set of features, and whether
 * the scenario has finished
 */
interface SseState {
  connection?: SseConnection;
  lastEventId?: string;
  finished?: boolean;
}

function sseState(world: SdkWorld): SseState {
  const w = world as any;
  if (!w.sseLastEventIdState) {
    w.sseLastEventIdState = {};
  }
  return w.sseLastEventIdState as SseState;
}

function openConnection(world: SdkWorld): SseConnection {
  const connection = sseState(world).connection;
  expect(connection, 'no SSE connection is open').to.not.be.undefined;
  return connection;
}

/** closes any connection the scenario has open, and opens a new one it keeps even while it is still connecting */
async function reconnect(state: SseState, url: string, lastEventId?: string): Promise<SseConnection> {
  // a step that timed out keeps its retry loop running after After: it must not open a connection nothing will close
  if (state.finished) {
    throw new Error('the scenario has finished, not opening another SSE connection');
  }
  state.connection?.close();
  const connection = new SseConnection(url);
  state.connection = connection;
  await connection.connect(lastEventId);
  return connection;
}

function streamUrl(world: SdkWorld, sdkVersion?: string): string {
  // a client evaluated key: SSE does not take server evaluated keys everywhere
  const sdkUrl = world.serviceAccountPermission.sdkUrlClientEval;
  expect(sdkUrl, 'the service account has no client evaluated key').to.not.be.undefined;
  const query = sdkVersion ? `?sdk_version=${encodeURIComponent(sdkVersion)}` : '';
  return `${world.featureUrl}/features/${sdkUrl}${query}`;
}

/** the `features` event that has the scenario's feature with the value MR saved, if one has arrived */
function featuresEventWithTheSavedValue(world: SdkWorld, connection: SseConnection, version: number): SseEvent | undefined {
  return connection.events.find(e => {
    if (e.event !== 'features') return false;
    const feature = (JSON.parse(e.data) as Array<any>).find(f => f.key === world.feature.key);
    return feature !== undefined && feature.version === version;
  });
}

// a REST only Edge has no SSE. Discovery knows which Edge it found, even when the backend is remote.
Before({tags: '@needs-sse'}, function () {
  return BackendDiscovery.supportsSSE ? undefined : 'skipped';
});

// a failed step must not leave the stream open, nor let a retry still running open another
After(function () {
  const state = sseState(this as SdkWorld);
  state.finished = true;
  state.connection?.close();
});

When('I open the SSE feature stream with no sdk version', async function () {
  const world = this as SdkWorld;
  const state = sseState(world);
  const saved = await world.getFeatureValue();

  // the new environment and the value just set take a moment to reach the cache: until then Edge says it doesn't
  // know the key, or sends an older set of features, so reconnect until the full set has what MR saved
  await waitForExpect(async () => {
    const connection = await reconnect(state, streamUrl(world));
    await waitForExpect(() => {
      expect(featuresEventWithTheSavedValue(world, connection, saved.version)).to.not.be.undefined;
    }, 3000, 200);
  }, 20000, 500);
});

async function reconnectWithLastEventId(world: SdkWorld, sdkVersion?: string) {
  const state = sseState(world);
  expect(state.lastEventId, 'there is no last event id to send').to.not.be.undefined;
  await reconnect(state, streamUrl(world, sdkVersion), state.lastEventId);
}

When('I open the SSE feature stream with no sdk version and the last event id', async function () {
  await reconnectWithLastEventId(this as SdkWorld);
});

When('I open the SSE feature stream with sdk version {string} and the last event id', async function (sdkVersion: string) {
  await reconnectWithLastEventId(this as SdkWorld, sdkVersion);
});

Then('the SSE stream sends all of the features, with the feature value {word}', async function (value: string) {
  const world = this as SdkWorld;
  const connection = openConnection(world);
  const expected = value === 'true';

  await waitForExpect(() => {
    const features = connection.events.find(e => e.event === 'features');
    expect(features, `no features were sent, the events were ${JSON.stringify(connection.events)}`).to.not.be.undefined;
    const feature = (JSON.parse(features.data) as Array<any>).find(f => f.key === world.feature.key);
    expect(feature, `the features sent do not include ${world.feature.key}`).to.not.be.undefined;
    expect(feature.value).to.eq(expected);
    expect(features.id, 'the features were sent without an event id').to.not.be.undefined;
  }, 10000, 200);
});

When('I close the SSE stream, keeping the event id of its features', function () {
  const world = this as SdkWorld;
  const state = sseState(world);
  const connection = openConnection(world);
  const features = connection.events.filter(e => e.event === 'features');
  expect(features, 'the stream sent no features').to.not.be.empty;
  state.lastEventId = features[features.length - 1].id;
  expect(state.lastEventId, 'the features were sent without an event id').to.not.be.undefined;
  connection.close();
  state.connection = undefined;
});

Then('the SSE stream sends no features for {int} seconds', async function (seconds: number) {
  const world = this as SdkWorld;
  const connection = openConnection(world);

  await new Promise(resolve => setTimeout(resolve, seconds * 1000));

  expect(connection.featureEvents(),
    `the SDK already has the features, but they were sent again: ${JSON.stringify(connection.events)}`).to.be.empty;
  // it is still connected: a failure or the connection going away would also send no features
  expect(connection.ended, `the stream ended: ${JSON.stringify(connection.events)}`).to.be.false;
  expect(connection.events.filter(e => e.event === 'failure' || e.event === 'bye'),
    'the stream failed or said goodbye').to.be.empty;
});

Then('the SSE stream sends the feature with the value {word}', async function (value: string) {
  const world = this as SdkWorld;
  const connection = openConnection(world);
  const expected = value === 'true';

  await waitForExpect(() => {
    const update = connection.events.find(e => {
      if (e.event !== 'feature') return false;
      const feature = JSON.parse(e.data);
      return feature.key === world.feature.key && feature.value === expected;
    });
    expect(update, `the change to ${world.feature.key} was not sent: ${JSON.stringify(connection.events)}`)
      .to.not.be.undefined;
  }, 20000, 200);

  // only the change, never the full set again
  expect(connection.events.filter(e => e.event === 'features')).to.be.empty;
});

When('I close the SSE stream', function () {
  const world = this as SdkWorld;
  const state = sseState(world);
  state.connection?.close();
  state.connection = undefined;
});
