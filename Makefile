.PHONY: docs docs-javadoc docs-build docs-serve docs-stop docs-clean docs-snapshot docs-check

PORT ?= 4173

# Full local documentation build: Javadoc + OpenAPI pages + TypeDoc + VitePress.
docs: docs-build

docs-javadoc:
	cd backend && ./gradlew --no-daemon javadoc

docs-build: docs-javadoc
	cd docs-portal && npm ci --no-audit --no-fund && npm run docs:build && npm run check

# Build the docs image from repo root and serve static documentation on 127.0.0.1:$(PORT).
docs-serve:
	docker build -f docs-portal/Dockerfile -t 67-cards-docs .
	-docker rm -f 67-cards-docs
	docker run -d --rm --name 67-cards-docs -p 127.0.0.1:$(PORT):80 67-cards-docs

docs-stop:
	-docker stop 67-cards-docs

docs-clean:
	rm -rf docs-portal/node_modules docs-portal/docs/.vitepress/cache docs-portal/docs/.vitepress/dist \
		docs-portal/docs/frontend docs-portal/docs/api docs-portal/docs/public/api \
		docs-portal/docs/public/javadoc docs-portal/docs/public/versions.json

# Fetch a fresh OpenAPI snapshot from a locally running backend.
docs-snapshot:
	curl -fsS http://127.0.0.1:16768/v3/api-docs -o docs-portal/snapshots/0.0.1/openapi.json

docs-check:
	cd docs-portal && npm run check:links
