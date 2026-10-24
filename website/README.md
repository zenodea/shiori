# Shiori website

A plain static site: no framework, package installation, or build step.

From the repository root:

```sh
python3 -m http.server 8000 --bind 127.0.0.1 --directory website
```

Open <http://127.0.0.1:8000>. Stop the server with Ctrl-C. The files can also be served by any static host, including under a subdirectory; asset paths are relative.

- `index.html` preserves the approved landing-page layout and its CSS-drawn Kindle illustration. Layout styles stay next to their markup.
- `styles.css` contains animations, focus styling and narrow-screen adjustments.
- `petals.js` provides scroll-driven wind, click/hover bursts and gentle settling. A burst creates extra petals or reuses only retired offscreen ones—never visible ones. At most 3,000 transient petals are retained. Motion pauses in hidden tabs and is disabled when reduced motion is requested, including preference changes while the page is open.
- `assets/` copies the repository logo and light/dark app screenshots. To refresh them:

  ```sh
  cp .github/assets/logo.png website/assets/logo.png
  cp app/screenshots/{light,dark}.png website/assets/
  ```

All download buttons open the [latest GitHub release](https://github.com/zenodea/Shiori/releases/latest). Publishing the site does not publish a release.

Inter, Noto Serif JP and Noto Sans JP load from Google Fonts; system-font fallbacks keep the content usable offline. Images, styles and animation code are local. Without JavaScript the complete page and download links still work, without petal effects.
