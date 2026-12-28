/**
 * Checks that every page of the Admin UI, and every picture in the documentation, is shown by a scenario or is listed in
 * coverage.json as not shown. Run it with `pnpm run coverage`; it needs no FeatureHub.
 */
import * as fs from 'fs';
import * as path from 'path';

const root = path.resolve(import.meta.dirname, '..');
const repository = path.resolve(root, '../..');
const known = JSON.parse(fs.readFileSync(path.join(root, 'coverage.json'), 'utf-8'));
const problems = [];

function files(folder, ending) {
  return fs.readdirSync(folder, { recursive: true })
    .filter((f) => f.endsWith(ending)).map((f) => path.join(folder, f));
}

// ---- the pictures
const images = path.join(repository, 'docs/modules/ROOT/images');
const pages = files(path.join(repository, 'docs/modules/ROOT/pages'), '.adoc').map((f) => fs.readFileSync(f, 'utf-8')).join('\n');
const used = new Set([...pages.matchAll(/image::?([^\s[]+\.png)\[/g)].map((m) => m[1]));
const scenarios = files(path.join(root, 'scenarios'), '.scenario.ts').map((f) => fs.readFileSync(f, 'utf-8')).join('\n');
const taken = new Set([...scenarios.matchAll(/shot\('([^']+)'/g)].map((m) => m[1]));

for (const image of used) {
  const themed = /^(.*)-light\.png$/.exec(image);
  if (!fs.existsSync(path.join(images, image))) problems.push(`${image} is in the documentation, but there is no such picture`);
  if (themed) {
    if (!taken.has(themed[1])) problems.push(`${image} is in the documentation, but no scenario takes it`);
    if (!fs.existsSync(path.join(images, `${themed[1]}-dark.png`))) problems.push(`${image} has no dark picture beside it`);
  } else if (!known.externalImages.names.includes(image) && !known.todoImages.includes(image)) {
    problems.push(`${image} is not taken by a scenario: write one, or list it in coverage.json`);
  }
}
for (const name of taken) {
  if (!used.has(`${name}-light.png`)) problems.push(`a scenario takes ${name}, but no page shows ${name}-light.png`);
}
for (const image of [...known.todoImages, ...known.externalImages.names]) {
  if (!used.has(image)) problems.push(`coverage.json lists ${image}, which no page shows any more`);
}

// ---- the pages of the Admin UI
const config = path.join(repository, 'admin-frontend/open_admin_app/lib/config');
const names = new Map([...fs.readFileSync(path.join(config, 'route_names.dart'), 'utf-8')
  .matchAll(/const (\w+) = '([^']+)'/g)].map((m) => [m[1], m[2]]));
const routes = [...fs.readFileSync(path.join(config, 'routes.dart'), 'utf-8').matchAll(/router\.define\(\s*(?:['"]([^'"]+)['"]|(\w+))/g)]
  .map((m) => m[1] ?? names.get(m[2]) ?? m[2]);
if (routes.length === 0) problems.push('no routes were found in routes.dart: has the way they are defined changed?');
const listed = [...Object.keys(known.routesShown), ...known.todoRoutes, ...known.routesNotShown.names];
for (const route of routes) {
  if (!listed.includes(route)) problems.push(`the page ${route} is not shown by a scenario: write one, or list it in coverage.json`);
}
for (const route of listed) {
  if (!routes.includes(route) && !known.routesNotShown.names.includes(route)) problems.push(`coverage.json lists ${route}, which the Admin UI no longer has`);
}

console.log(`Pictures: ${taken.size} taken by scenarios, ${known.todoImages.length} old ones still to do, `
  + `${known.externalImages.names.length} that can't be.`);
console.log(`Admin UI pages: ${Object.keys(known.routesShown).length} shown, ${known.todoRoutes.length} still to do.`);
if (process.argv.includes('--todo')) console.log([...known.todoImages, ...known.todoRoutes].join('\n'));
if (problems.length > 0) {
  console.error(`\n${problems.map((p) => `- ${p}`).join('\n')}`);
  process.exit(1);
}
