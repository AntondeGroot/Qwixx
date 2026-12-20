import { CellTag, SheetCell, SheetLayout } from '../../generated/model/models';

// One auto-cross connector between two linked cells, derived purely from the layout's AutoCross tags.
// Pixel geometry is measured later from the real DOM (see ConnectorOverlayComponent) — this stays a
// pure, testable function of the layout alone.
export interface ConnectorLink {
  aId: string;
  bId: string;
}

// All connector links in a sheet. Both linked cells point at each other, so each pair is
// deduplicated. Links whose target cell is missing from the layout are skipped.
export function computeConnectorLinks(layout: SheetLayout): ConnectorLink[] {
  const index = new Map<string, SheetCell>();
  for (const row of layout.rows) for (const cell of row.cells) index.set(cell.id, cell);

  const links: ConnectorLink[] = [];
  const seenPairs = new Set<string>();
  for (const row of layout.rows) {
    for (const cell of row.cells) {
      for (const target of autoCrossTargets(cell, index)) {
        addLink(links, seenPairs, cell, target);
      }
    }
  }
  return links;
}

// The existing cells this cell auto-crosses (its AUTO_CROSS tag targets present in the layout).
function autoCrossTargets(cell: SheetCell, index: Map<string, SheetCell>): SheetCell[] {
  const targets: SheetCell[] = [];
  for (const tag of cell.tags ?? []) {
    if (tag.type !== CellTag.TypeEnum.AUTO_CROSS || !tag.target) continue;
    const target = index.get(tag.target);
    if (target) targets.push(target);
  }
  return targets;
}

function addLink(links: ConnectorLink[], seenPairs: Set<string>, cell: SheetCell, target: SheetCell): void {
  const key = [cell.id, target.id].sort((a, b) => a.localeCompare(b)).join('|');
  if (seenPairs.has(key)) return;
  seenPairs.add(key);
  links.push({ aId: cell.id, bId: target.id });
}
