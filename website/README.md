# Shiori website

A plain static site: no framework, package installation, or build step.

From the repository root:

```sh
python3 -m http.server 8000 --bind 127.0.0.1 --directory website
```

Open <http://127.0.0.1:8000>. Stop the server with Ctrl-C. The files can also be served by any static host, including under a subdirectory; asset paths are relative.

- `index.html` preserves the approved landing-page layout and its CSS-drawn Kindle illustration. Layout styles stay next to their markup.
- `styles.css` contains the manga cursors, animations, focus styling and narrow-screen adjustments.
- `petals.js` keeps petals at the very bottom of the page. Reaching the footer, or bringing the "Get Shiori" heading to the middle of the screen, sends a gust of petals down and to the left that slows and passes, leaving a few drifting petals while you stay there. Any scroll up sends a gust that blows every petal off the left of the screen; scrolling back down brings another gust. Clicks do nothing. Petals are painted on one canvas and the loop sleeps when none are on screen. Motion pauses in hidden tabs and is disabled when reduced motion is requested, including preference changes while the page is open.
- `manga.js` reveals sections, sound-effect lettering and the numbered covers as they scroll in, turns the hero Kindle's pages (click it to turn one), and grows the 栞 bookmark ribbon with scroll progress. Without it every section is simply visible.
- `assets/` copies the repository logo and light/dark app screenshots. To refresh them:

  ```sh
  cp .github/assets/logo.png website/assets/logo.png
  cp app/screenshots/{light,dark}.png website/assets/
  ```

All download buttons open the [latest GitHub release](https://github.com/zenodea/Shiori/releases/latest). Publishing the site does not publish a release.

Inter, Noto Serif JP and Noto Sans JP load from Google Fonts; system-font fallbacks keep the content usable offline. Images, styles and animation code are local. Without JavaScript the complete page and download links still work, without petals or animations.
