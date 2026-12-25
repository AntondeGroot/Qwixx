import stylelint from 'stylelint';

/**
 * Every `:hover` rule must sit inside `@media (hover: hover)`. On a touch screen nothing can leave an
 * element, so after a tap the browser keeps `:hover` applied until the next tap elsewhere: a button
 * that grows on hover stays enlarged. No built-in rule can check this, because they see the selector
 * but not the media query around it.
 */
export const ruleName = 'qwixx/hover-needs-pointer';

const messages = stylelint.utils.ruleMessages(ruleName, {
  unguarded: (selector) =>
    `"${selector}" stays applied after a tap on a touch screen. Wrap it in "@media (hover: hover) and (pointer: fine)"`,
});

// The lookbehind keeps `any-hover: hover` from counting: it also matches a phone with a paired mouse.
const HOVER_QUERY = /(?<![-\w])hover\s*:\s*hover\b/i;

function isInsideHoverQuery(rule) {
  for (let node = rule.parent; node; node = node.parent) {
    if (node.type === 'atrule' && node.name.toLowerCase() === 'media' && HOVER_QUERY.test(node.params)) {
      return true;
    }
  }
  return false;
}

const rule = (enabled) => (root, result) => {
  if (!enabled) return;
  root.walkRules(/:hover\b/i, (node) => {
    if (isInsideHoverQuery(node)) return;
    stylelint.utils.report({ ruleName, result, node, message: messages.unguarded(node.selector), word: ':hover' });
  });
};
rule.ruleName = ruleName;
rule.messages = messages;

export default stylelint.createPlugin(ruleName, rule);
