import hoverNeedsPointer, { ruleName as hoverRule } from './stylelint/hover-needs-pointer.mjs';

export default {
  extends: ['stylelint-config-standard'],
  plugins: [hoverNeedsPointer],
  reportNeedlessDisables: true,
  rules: {
    [hoverRule]: true,

    // ── Off or loosened for good ─────────────────────────────────────────────
    // Class names use BEM (`score-box__top`), which the kebab-case pattern rejects.
    'selector-class-pattern': null,
    // Angular rewrites `:host` and `::ng-deep` at build time; these judge them as real shadow DOM.
    'selector-no-invalid': null,
    'selector-no-unmatchable': null,
    'selector-pseudo-element-no-unknown': [true, { ignorePseudoElements: ['ng-deep'] }],
    // Safari still needs the prefix.
    'property-no-vendor-prefix': [true, { ignoreProperties: ['-webkit-user-select'] }],
    // Blank lines are a matter of taste, and Prettier leaves them alone.
    'at-rule-empty-line-before': null,
    'comment-empty-line-before': null,
    'custom-property-empty-line-before': null,
    'declaration-empty-line-before': null,
    'rule-empty-line-before': null,
  },
};
