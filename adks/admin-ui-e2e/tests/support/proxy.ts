/**
 * Playwright does not read HTTPS_PROXY by itself: when it is set (behind a company proxy, or in a cloud sandbox), the
 * browser and the MR API calls are sent through it.
 */
const server = process.env.HTTPS_PROXY ?? process.env.https_proxy;

export const proxy = server ? { server, bypass: process.env.NO_PROXY ?? process.env.no_proxy } : undefined;
