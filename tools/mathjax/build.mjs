import {build} from 'esbuild';
import {mkdir, copyFile} from 'node:fs/promises';
const destination = new URL('../../assets/mathjax/', import.meta.url);
await mkdir(destination, {recursive: true});
await build({entryPoints: [new URL('./render.js', import.meta.url).pathname],
  outfile: new URL('mathjax-svg.js', destination).pathname, bundle: true, format: 'iife',
  globalName: 'ShedMathJax', platform: 'browser', target: 'es2022', minify: true,
  alias: {'#default-font': '@mathjax/mathjax-tex-font/mjs'}, legalComments: 'eof'});
await copyFile(new URL('./node_modules/@mathjax/src/LICENSE', import.meta.url), new URL('LICENSE', destination));
await copyFile(new URL('./node_modules/mhchemparser/LICENSE.txt', import.meta.url), new URL('MHCHEM_LICENSE.txt', destination));
