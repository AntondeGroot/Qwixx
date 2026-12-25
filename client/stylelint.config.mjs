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

    // ── Ratchet ──────────────────────────────────────────────────────────────
    // Broken by existing code when Stylelint was added (count in brackets). Turn them on one at a time.
    // TODO: rgba(0, 0, 0, 0.5) → rgb(0 0 0 / 50%); `stylelint --fix` does all three (125 each).
    'alpha-value-notation': null,
    'color-function-alias-notation': null,
    'color-function-notation': null,
    // TODO: these can change which style wins, so check the result on screen (5 and 2).
    'no-descending-specificity': null,
    'no-duplicate-selectors': null,
    // TODO: small, also fixable with `--fix` (6, 2, 1, 1).
    'declaration-block-no-redundant-longhand-properties': null,
    'color-hex-length': null,
    'length-zero-no-unit': null,
    'media-feature-range-notation': null,
  },
};
