# The context is a clean checkout of the web; "lab" is this folder (see compose.yml).
FROM node:24-slim AS build
WORKDIR /web
COPY package.json package-lock.json ./
RUN npm ci --ignore-scripts --no-audit --no-fund
COPY . .
ARG VITE_API_BASE_URL
ENV VITE_API_BASE_URL=$VITE_API_BASE_URL VITE_WORKSHOP_CLOSURE_ENABLED=true
# Outside of development the web refuses an API without HTTPS, which this copy does not have. Only that check is relaxed.
RUN sed -i 's/development: import.meta.env.DEV,/development: true,/' src/api/axios.ts && grep -q 'development: true,' src/api/axios.ts
COPY --from=lab insecure-context.js public/lab-insecure-context.js
RUN sed -i 's#<head>#<head><script src="/lab-insecure-context.js"></script>#' index.html && npm run build && grep -q lab-insecure-context dist/app.html

FROM node:24-slim
WORKDIR /web
COPY --from=build /web/dist dist
COPY --from=build /web/worker worker
COPY --from=lab serve.mjs .
USER node
CMD ["node", "serve.mjs"]
