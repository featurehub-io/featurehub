import { test } from '@playwright/test';

/**
 * Running against FeatureHub SaaS (such as the staging site https://app.test.featurehub.dev) rather than an open source
 * install. SaaS has no password sign-in (only Google, GitHub, Azure and SAML), so the tests cannot sign in or register
 * people the way they do on party-server. Instead they act as one person who is already signed in: the bearer token
 * from that person's browser session, given as FEATUREHUB_SAAS_TOKEN.
 *
 * To get it, sign in to the site in your own browser, open the developer tools, and copy the value of the
 * `mf-bearer-token` cookie (Application, Cookies in Chrome; Storage, Cookies in Firefox).
 */
export const saas = {
  token: process.env.FEATUREHUB_SAAS_TOKEN,
  /** The cookie the SaaS Admin UI keeps its bearer token in (open source uses `bearer-token`). */
  cookie: process.env.FEATUREHUB_SAAS_COOKIE ?? 'mf-bearer-token',
  /** The organisation to test in, by id or name, for someone in more than one. Default: the first. */
  organisation: process.env.FEATUREHUB_SAAS_ORGANISATION,
};

export function isSaas(): boolean {
  return !!saas.token;
}

/**
 * Skips every test in the file on SaaS. Call it at the top of a file whose tests sign in as people it registers
 * (with MrApi.createPerson), as SaaS only lets people in through an identity provider.
 */
export function skipOnSaas(reason = 'needs people registered with a password, which SaaS does not have') {
  test.skip(isSaas(), reason);
}
