# the browsers come with the image: its version must match @playwright/test in package.json
FROM mcr.microsoft.com/playwright:v1.65.2-noble

WORKDIR /app
COPY package.json package-lock.json tsconfig.json playwright.config.ts run-docker.sh /app/
RUN npm ci --no-audit --no-fund
COPY tests /app/tests/

CMD ["/app/run-docker.sh"]
