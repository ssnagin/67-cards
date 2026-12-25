# syntax=docker/dockerfile:1

# 1. Javadoc for backend classes/methods
FROM eclipse-temurin:25-jdk AS javadoc
WORKDIR /src
COPY backend/ backend/
RUN chmod +x backend/gradlew && cd backend && ./gradlew --no-daemon javadoc

# 2. TypeDoc + OpenAPI markdown + VitePress static site
FROM node:24-alpine AS web
WORKDIR /workspace
COPY docs-portal/ docs-portal/
COPY frontend/app/ frontend/app/
COPY frontend/tsconfig.json frontend/tsconfig.json
COPY --from=javadoc /src/backend/build/docs/javadoc /workspace/backend/build/docs/javadoc
WORKDIR /workspace/docs-portal
RUN npm ci --no-audit --no-fund
RUN DOCS_SKIP_TYPEDOC=0 npm run docs:build && npm run check

# 3. Static server
FROM nginx:1.27-alpine
COPY --from=web /workspace/docs-portal/docs/.vitepress/dist /usr/share/nginx/html
COPY docs-portal/nginx.conf /etc/nginx/conf.d/default.conf
EXPOSE 80
