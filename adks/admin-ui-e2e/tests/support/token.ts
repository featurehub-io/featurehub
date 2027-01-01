import { test } from '@playwright/test';

/**
 * Running as someone already signed in, for a FeatureHub that has no password sign-in (one that signs people in only
 * through an identity provider). The tests then cannot sign in or register people with a password: they act as the
 * person whose bearer token FEATUREHUB_TOKEN is, in the Admin UI and the MR API.
 *
 * - FEATUREHUB_TOKEN: the bearer token, such as the value of the Admin UI's token cookie in a signed-in browser.
 * - FEATUREHUB_TOKEN_COOKIE: the cookie the Admin UI keeps that token in. Default `bearer-token`.
 * - FEATUREHUB_MR_URL: the URL that `/mr-api` is under, if not FEATUREHUB_ADMIN_URL. For an MR API at
 *   `https://host/prefix/mr-api`, it is `https://host/prefix`.
 *
 * The token belongs to a real person, so with it set playwright.config.ts records no traces, which would keep it.
 */
export const tokenSession = {
  token: process.env.FEATUREHUB_TOKEN,
  cookie: process.env.FEATUREHUB_TOKEN_COOKIE ?? 'bearer-token',
  mrUrl: process.env.FEATUREHUB_MR_URL,
};

/** Whether the tests run as the person FEATUREHUB_TOKEN belongs to. */
export function usingToken(): boolean {
  return !!tokenSession.token;
}

/**
 * Skips when running with FEATUREHUB_TOKEN: every test in the file when called at the top of it, or the test it is
 * called in. Call it at the top of a file whose tests all sign in as people it registers with a password, or that
 * changes settings of the whole installation, which is likely not only for tests. A test that
 * makes one (MrApi.createPerson), signs in to the MR API as one (MrApi.connectAs) or signs in to the Admin UI as anyone
 * else (signIn) is skipped by those already.
 */
export function skipWithToken(reason = 'needs people registered with a password, and FEATUREHUB_TOKEN is set') {
  test.skip(usingToken(), reason);
}
