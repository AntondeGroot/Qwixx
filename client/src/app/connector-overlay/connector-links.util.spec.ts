import { CellTag, SheetLayout } from '../../generated/model/models';
import { computeConnectorLinks } from './connector-links.util';

const auto = (target: string) => ({ type: CellTag.TypeEnum.AUTO_CROSS, target });

// r0.upper ↔ r1.lower is a mutual pair.
const layout = {
  rows: [
    {
      id: 'r0',
      cells: [{ id: 'upper', position: 7, color: 'RED', tags: [auto('lower')] }],
    },
    {
      id: 'r1',
      cells: [{ id: 'lower', position: 7, color: 'YELLOW', tags: [auto('upper')] }],
    },
  ],
} as unknown as SheetLayout;

describe('connector-links', () => {
  it('deduplicates a mutual pair into a single link', () => {
    expect(computeConnectorLinks(layout)).toEqual([{ aId: 'upper', bId: 'lower' }]);
  });

  it('skips a link whose target cell is missing from the layout', () => {
    const dangling = {
      rows: [{ id: 'r', cells: [{ id: 'a', position: 0, color: 'RED', tags: [auto('ghost')] }] }],
    } as unknown as SheetLayout;
    expect(computeConnectorLinks(dangling)).toEqual([]);
  });
});
