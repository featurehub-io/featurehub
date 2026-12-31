# Keeping the scenarios up to date

Read `README.md` first for what this makes and how to run it. Everything here is shown to the public.

## After the Admin UI has changed

1. `bin/build-party-server.sh`, then `bin/run.sh screenshots`.
2. Fix the scenarios that fail. Look in `test-results/` at the picture and `error-context.md`, which lists the controls that
   were on the page. If the way to do something has changed, change the narration as well.
3. Look at every picture `git status` lists, light and dark. A run that passes only shows that the controls were there.
4. `pnpm run coverage`. Add scenarios for new pages, or list them in `coverage.json`.
5. `bin/run.sh videos <the scenarios that changed>`, then watch the videos, or look at frames taken from them with
   `ffmpeg -ss <seconds> -i <video> -frames:v 1 frame.png`.

## Writing a scenario

A scenario is a file `scenarios/<area>/<number>-<name>.scenario.ts`. Copy one that is there. The numbers go from simple to
complex, and each scenario shows one thing somebody wants to do.

- `narration` has every line that is said. `say('line', action)` says it while the action is done, and the next line waits
  for both. Every line has to be said once.
- `prepare` makes what is needed but is not the subject, through the API (`World`), before the recording starts. What the
  scenario is about is always done in the Admin UI.
- Every scenario makes an application of its own, and never depends on another having run. If a page lists all of a
  portfolio's applications, it also has a portfolio of its own, from `portfolios` in `src/world.ts`.
- `getting-started/01-first-run` is the only one that sees a FeatureHub nobody has set up (`fromEmpty`), so it is played
  first. It has to leave behind what `World` makes when that scenario isn't played.
- A scenario in `single-sign-on/` has `signOn`, with settings FeatureHub only reads when it starts. It gets a Keycloak, with
  everybody in `people` in it, and an empty FeatureHub, both its own. `signOn.restart` changes the settings, but keeps the data.
- `shot('name', crop)` takes `name-light.png` and `name-dark.png`. Use them as `image::name-light.png[...]` in a page, and
  delete the old picture. Crop to what the text is about: `around` some controls, or `pageOnly`.
- The browser calls the server `http://featurehub.example.com`, so links on a page look like a company's. A picture of an API key
  or a link with a token in it is new in every run: if nothing else in it changed, `git checkout` it.
- `fh_portfolios` and `fh-add-user` show everything that is in FeatureHub, so take them from a run of all the scenarios.
- Click with `ui.click`, never `locator.click()`: it also hides the outline that is for people using the keyboard.
- Find controls as `adks/admin-ui-e2e/README.adoc` says: by test id, else by role and name, never by position. If a control
  can't be found that way, give it an `FHTestId` in the Admin UI.
- If a page gets shorter while it is scrolled, as when a panel closes, Flutter can leave its accessibility tree where it
  was until the page changes again: controls are then found in the wrong place. Do what needs a place, such as dragging,
  before that.
- Wait for what should appear (`expect(...)`, `ui.settled()`), never for a length of time.
- A server-evaluated API key is for one user. Never show two users sharing one, or a context that changes to another user.

## Words

- Say what somebody wants to do and why, then do it. Short sentences, plain English, as if to a colleague.
- Check that what is said is true of what is on the screen, including the names of buttons and menus.
- The company is Meridian Voyages, with the people in `src/world.ts`. Keep names businesslike, and use several languages
  for people, applications, features and descriptions. Feature keys and the narration are in English.
- Use only `example.com` addresses, and nothing that belongs to a real person or company.

## Systems outside FeatureHub

Use a stand-in on this machine, never a real service: a small HTTP
server for webhooks and Slack (`src/receiver.ts`: anything FeatureHub sends to an `http://` address arrives there), calls to the SCIM API for a
directory, an MCP client for an AI agent, and Keycloak in Docker for single sign-on (`src/sign-on.ts`). The pictures of Slack's and Google
Analytics' own sites are listed in `coverage.json` as `externalImages`, and are kept up to date by hand.
