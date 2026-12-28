import * as os from 'os';
import * as path from 'path';

/**
 * What a run makes: `video` records each scenario with its speech, in the light theme. `light` and `dark` go through
 * the same scenarios as fast as they can, and take their screenshots.
 */
export type Mode = 'video' | 'light' | 'dark';

export const mode = (process.env.DOCS_MEDIA_MODE ?? 'light') as Mode;
if (!['video', 'light', 'dark'].includes(mode)) throw new Error(`DOCS_MEDIA_MODE is "${mode}": use video, light or dark`);

/** Where the party server really is. */
export const server = process.env.FEATUREHUB_ADMIN_URL ?? 'http://localhost:18085';
/** What the browser calls it, so the addresses on the pages look like a company's own, and never change. */
export const address = 'http://featurehub.example.com';

/** Where bin/run.sh has the party server send what it sends to other systems: see src/receiver.ts. */
export const receiverPort = Number(new URL(server).port) + 1000;

/** The scenarios about single sign-on start a Keycloak and a party server of their own: see src/sign-on.ts. */
export const directoryPort = receiverPort + 1000;
export const signOnPort = directoryPort + 1000;
export const signOnServer = `http://localhost:${signOnPort}`;
/** What the browser, and FeatureHub, call that Keycloak. */
export const directoryAddress = 'http://login.example.com';
export const image = process.env.DOCS_MEDIA_IMAGE ?? 'featurehub/party-server:docs-media';
export const keycloakImage = process.env.DOCS_MEDIA_KEYCLOAK_IMAGE ?? 'quay.io/keycloak/keycloak:26.4';

const home = os.homedir();
export const root = path.resolve(__dirname, '..');
export const repository = path.resolve(root, '../..');
export const imagesFolder = path.join(repository, 'docs/modules/ROOT/images');

/** Recordings are large and made again and again, so they are never kept in the repository. */
export const videosFolder = process.env.DOCS_MEDIA_VIDEOS ?? path.join(home, 'projects/fh/videos');
/** How many recordings of each scenario to keep: the oldest are deleted. */
export const recordingsKept = 3;

export const voice = process.env.DOCS_MEDIA_VOICE ?? 'af_heart';
export const speed = Number(process.env.DOCS_MEDIA_SPEED ?? '1');
