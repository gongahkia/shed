import {mathjax} from '@mathjax/src/js/mathjax.js';
import {TeX} from '@mathjax/src/js/input/tex.js';
import {SVG} from '@mathjax/src/js/output/svg.js';
import {liteAdaptor} from '@mathjax/src/js/adaptors/liteAdaptor.js';
import {RegisterHTMLHandler} from '@mathjax/src/js/handlers/html.js';
import '@mathjax/src/js/input/tex/base/BaseConfiguration.js';
import '@mathjax/src/js/input/tex/ams/AmsConfiguration.js';
import '@mathjax/src/js/input/tex/newcommand/NewcommandConfiguration.js';
import '@mathjax/src/js/input/tex/configmacros/ConfigMacrosConfiguration.js';
import '@mathjax/src/js/input/tex/textmacros/TextMacrosConfiguration.js';
import '@mathjax/src/js/input/tex/boldsymbol/BoldsymbolConfiguration.js';
import '@mathjax/src/js/input/tex/cancel/CancelConfiguration.js';
import '@mathjax/src/js/input/tex/mathtools/MathtoolsConfiguration.js';
import '@mathjax/src/js/input/tex/mhchem/MhchemConfiguration.js';
import '@mathjax/src/js/input/tex/braket/BraketConfiguration.js';
import '@mathjax/src/js/input/tex/physics/PhysicsConfiguration.js';
import '@mathjax/src/js/input/tex/color/ColorConfiguration.js';

// The GraalJS runtime bundled with Mermaid predates this ES2022 convenience method.
Object.hasOwn ??= (object, property) => Object.prototype.hasOwnProperty.call(object, property);
const adaptor = liteAdaptor();
RegisterHTMLHandler(adaptor);
export const version = mathjax.version;
export function render(formula, display, size, color) {
  // A fresh input jax prevents user-defined macros leaking between documents/formulas.
  const tex = new TeX({packages: ['base', 'ams', 'newcommand', 'configmacros',
    'textmacros', 'boldsymbol', 'cancel', 'mathtools', 'mhchem', 'braket', 'physics', 'color'],
    maxBuffer: 65536, maxTemplateSubtitutions: 1000, maxMacros: 1000,
    formatError(jax, error) { throw error; }});
  const output = new SVG({fontCache: 'none'});
  const document = mathjax.document('', {InputJax: tex, OutputJax: output});
  const node = document.convert(formula, {display, em: size, ex: size / 2, containerWidth: 4096});
  const svg = adaptor.firstChild(node);
  // Batik needs absolute dimensions; MathJax otherwise expresses them in ex units.
  const box = adaptor.getAttribute(svg, 'viewBox').split(/\s+/).map(Number);
  const scale = size / 1000;
  adaptor.setAttribute(svg, 'width', String(Math.max(1, Math.ceil(box[2] * scale))));
  adaptor.setAttribute(svg, 'height', String(Math.max(1, Math.ceil(box[3] * scale))));
  adaptor.setAttribute(svg, 'color', color);
  return adaptor.outerHTML(svg);
}
