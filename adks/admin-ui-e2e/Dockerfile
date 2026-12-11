# the browsers come with the image: its version must match @playwright/test in package.json
FROM mcr.microsoft.com/playwright:v1.65.2-noble

RUN npm install -g pnpm@11

WORKDIR /app
COPY package.json pnpm-lock.yaml tsconfig.json playwright.config.ts run-docker.sh /app/
RUN pnpm install --frozen-lockfile
COPY tests /app/tests/

CMD ["/app/run-docker.sh"]
