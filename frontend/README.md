# Shop frontend

The shop's Angular app. It calls the API through the gateway (`http://localhost:8080/api`), so start the backend
first (see the main [README](../README.md)).

The Angular CLI is not installed globally: the `npm` scripts and `npx ng` use the copy in `node_modules`.

| What | Command (in this folder) |
|---|---|
| Install the packages (first time, and after `package.json` changes) | `npm install` |
| Dev server on http://localhost:4200, reloads on every save | `npm start` |
| Unit tests (Vitest), once | `npx ng test --watch=false` |
| Unit tests, again on every save | `npm test` |
| Production build into `dist/shop/browser` | `npm run build` |
| Generate a component (`--dry-run` only shows what it would create) | `npx ng generate component <path/name>` |
