# DISHA Clinic Backend


## Homepage CMS integration (December 2026)

- The backend homepage contract uses the exact 14 IDs from `assets/js/schema.js`: `hero`, `stats`, `about`, `surgeon`, `spec`, `laser`, `atclinic`, `pguide`, `journey`, `herbal`, `reviews`, `visit`, `faq`, `cta`.
- Draft JSON is stored in the `page_sections` database rows (`draft_data`); Publish copies it to `published_data`. The public website must read only `GET /api/public/homepage`.
- Backend default port: `9094`. Ensure the Admin Panel and website origins are allowed by `app.cors.allowed-origins`.
- Run the backend, sign in to the Admin Panel, open Homepage Builder, then Save Draft and Publish. The first save seeds the DB from the Admin Panel's existing 14-section content.
- Homepage image data URLs are uploaded to `POST /api/homepage/image` before the draft is saved; the returned file URL is stored in the JSON.
- The public website connector is `assets/js/cms-live.js`. For a separate production API host, set `window.DISHACMS_API_BASE` before loading this script.
- The homepage public connector currently applies section visibility/order and the primary hero/statistics plus common heading/intro/image fields. Complex repeaters and every individual nested field still require a full selector-by-selector renderer pass before claiming complete visual parity.
