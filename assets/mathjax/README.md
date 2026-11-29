# Bundled MathJax

Official `@mathjax/src` **4.1.3** and `@mathjax/mathjax-tex-font` **4.1.3**, built with esbuild **0.28.2**.
The application runs the engine in its existing GraalJS runtime, with host/IO access disabled, and rasterizes its SVG path output with Batik. It does not load a web page, run Node, or download scripts/fonts at runtime.

Rebuild from the repository root:

```sh
cd tools/mathjax
npm ci
npm run build
```

The committed lockfile pins the build dependencies. The wrapper is `tools/mathjax/render.js`; generated `mathjax-svg.js` is packaged into the application JAR. MathJax and the SVG font data use Apache-2.0; see LICENSE. Bundled mhchem parser licensing is in MHCHEM_LICENSE.txt. Upstream: https://github.com/mathjax/MathJax-src and https://github.com/mathjax/MathJax-fonts.

The bundle preloads base, AMS, newcommand, configmacros, textmacros, boldsymbol, cancel, mathtools, mhchem, braket, physics and color. Dynamic `require`/autoload, arbitrary HTML, external links/images and document-level LaTeX commands are intentionally unavailable. Macros are scoped to each expression. Input (64 KiB), macro expansion, SVG output (2 MiB), and raster dimensions are bounded; unsupported input remains visible as source.
