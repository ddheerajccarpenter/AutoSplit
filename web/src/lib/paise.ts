export type SpendingPeriod = 'DAY' | 'WEEK' | 'MONTH';

export type SplitMode = 'EQUAL' | 'EXACT' | 'PERCENTAGE' | 'SHARES' | 'ITEMISED';

export interface Member {
  id: string;
  displayName: string;
  email: string;
  sortOrder: number;
  upiId?: string | null;
}

export interface ExpenseLineItem {
  id: string;
  name: string;
  quantity: number;
  lineTotalPaise: number;
  memberWeights: Record<string, number>;
}

export interface ExpenseSplitDetails {
  items?: ExpenseLineItem[];
  taxPaise?: number;
  deliveryPaise?: number;
  tipPaise?: number;
  discountPaise?: number;
  weightsOrBps?: Record<string, number>;
  ruleName?: string | null;
}

export interface ExpenseRecord {
  id: string;
  clientOperationId: string;
  householdId: string;
  description: string;
  amountPaise: number;
  payerId: string;
  recordedById: string;
  purchaseDateIso: string;
  participantShares: Record<string, number>;
  payerContributions?: Record<string, number>;
  splitMode?: SplitMode;
  splitDetails?: ExpenseSplitDetails | null;
  category?: string;
  merchant?: string | null;
  notes?: string | null;
  version: number;
  createdAt: string;
}

export type SettlementStatus = 'AWAITING_CONFIRMATION' | 'CONFIRMED' | 'NOT_RECEIVED' | 'FAILED';

export interface SettlementRecord {
  id: string;
  clientOperationId: string;
  householdId: string;
  fromUserId: string;
  toUserId: string;
  amountPaise: number;
  status: SettlementStatus;
  paymentProvider?: 'UPI_MANUAL' | 'CASHFREE' | 'CASH';
  externalReference?: string | null;
  createdAt: string;
}

export function parseRupeesToPaise(raw: string): number | null {
  const cleaned = raw.trim().replaceAll(',', '').replaceAll('₹', '').trim();
  if (!/^\d+(\.\d{1,2})?$/.test(cleaned)) return null;
  const [whole, frac = ''] = cleaned.split('.');
  const paise = Number(whole) * 100 + Number(frac.padEnd(2, '0'));
  if (!Number.isSafeInteger(paise) || paise <= 0) return null;
  return paise;
}

export function parseNonNegativeRupeesToPaise(raw: string): number | null {
  const cleaned = raw.trim().replaceAll(',', '').replaceAll('₹', '').trim();
  if (cleaned === '') return 0;
  if (!/^\d+(\.\d{1,2})?$/.test(cleaned)) return null;
  const [whole, frac = ''] = cleaned.split('.');
  const paise = Number(whole) * 100 + Number(frac.padEnd(2, '0'));
  if (!Number.isSafeInteger(paise) || paise < 0) return null;
  return paise;
}

/**
 * Allocates `totalPaise` proportionally across positive integer weights using BigInt
 * Hamilton largest-remainder with ascending member-ID tie-breaking (100% identical to Android PaiseMath).
 */
export function allocateProportionalPaise(
  totalPaise: number,
  weightsByMemberId: Record<string, number>
): Record<string, number> {
  if (!Number.isInteger(totalPaise) || totalPaise < 0) {
    throw new Error('Total paise cannot be negative.');
  }
  const positiveEntries = Object.entries(weightsByMemberId)
    .filter(([, w]) => Number.isInteger(w) && w > 0)
    .sort(([a], [b]) => a.localeCompare(b));
  if (positiveEntries.length === 0) {
    throw new Error('At least one participant with positive weight is required.');
  }
  if (totalPaise === 0) {
    return Object.fromEntries(positiveEntries.map(([id]) => [id, 0]));
  }

  const totalBig = BigInt(totalPaise);
  const weightSum = positiveEntries.reduce((acc, [, w]) => acc + BigInt(w), 0n);

  const parts = positiveEntries.map(([id, w]) => {
    const num = totalBig * BigInt(w);
    const floorVal = Number(num / weightSum);
    const remNum = num % weightSum;
    return { id, floorVal, remNum };
  });

  const floorSum = parts.reduce((acc, p) => acc + p.floorVal, 0);
  const leftover = totalPaise - floorSum;

  const extraIds = new Set(
    [...parts]
      .sort((a, b) => {
        if (a.remNum !== b.remNum) return b.remNum > a.remNum ? 1 : -1;
        return a.id.localeCompare(b.id);
      })
      .slice(0, leftover)
      .map((p) => p.id)
  );

  const result: Record<string, number> = {};
  for (const p of parts) {
    result[p.id] = p.floorVal + (extraIds.has(p.id) ? 1 : 0);
  }
  return result;
}

export function splitEquallyInPaise(
  totalPaise: number,
  orderedMemberIds: string[]
): Record<string, number> {
  if (!Number.isInteger(totalPaise) || totalPaise <= 0) {
    throw new Error('Amount must be strictly positive in integer paise.');
  }
  if (orderedMemberIds.length === 0) {
    throw new Error('At least one participant is required.');
  }
  const uniqueIds = Array.from(new Set(orderedMemberIds));
  if (uniqueIds.length !== orderedMemberIds.length) {
    throw new Error('Duplicate participant IDs are not allowed.');
  }
  const weights: Record<string, number> = {};
  uniqueIds.forEach((id) => {
    weights[id] = 1;
  });
  return allocateProportionalPaise(totalPaise, weights);
}

export function splitByPercentagesInPaise(
  totalPaise: number,
  basisPointsByMemberId: Record<string, number>
): Record<string, number> {
  if (!Number.isInteger(totalPaise) || totalPaise <= 0) {
    throw new Error('Amount must be strictly positive.');
  }
  const positive = Object.fromEntries(Object.entries(basisPointsByMemberId).filter(([, v]) => v > 0));
  const sum = Object.values(positive).reduce((a, b) => a + b, 0);
  if (sum !== 10000) throw new Error('Percentages must total 100%.');
  return Object.fromEntries(
    Object.entries(allocateProportionalPaise(totalPaise, positive)).filter(([, v]) => v > 0)
  );
}

export function splitByWeightsInPaise(
  totalPaise: number,
  weightsByMemberId: Record<string, number>
): Record<string, number> {
  if (!Number.isInteger(totalPaise) || totalPaise <= 0) {
    throw new Error('Amount must be strictly positive.');
  }
  const positive = Object.fromEntries(Object.entries(weightsByMemberId).filter(([, v]) => v > 0));
  if (Object.keys(positive).length === 0) throw new Error('At least one positive weight required.');
  return Object.fromEntries(
    Object.entries(allocateProportionalPaise(totalPaise, positive)).filter(([, v]) => v > 0)
  );
}

export function computeItemisedSharesInPaise(
  items: ExpenseLineItem[],
  adjustments: { taxPaise?: number; deliveryPaise?: number; tipPaise?: number; discountPaise?: number }
) {
  if (items.length === 0) throw new Error('Add at least one item.');
  const itemSubtotals: Record<string, number> = {};
  let subtotal = 0;

  for (const item of items) {
    if (item.lineTotalPaise <= 0) throw new Error('Item price must be positive.');
    subtotal += item.lineTotalPaise;
    const alloc = allocateProportionalPaise(item.lineTotalPaise, item.memberWeights);
    for (const [uid, paise] of Object.entries(alloc)) {
      itemSubtotals[uid] = (itemSubtotals[uid] ?? 0) + paise;
    }
  }

  const netAdj =
    (adjustments.taxPaise ?? 0) +
    (adjustments.deliveryPaise ?? 0) +
    (adjustments.tipPaise ?? 0) -
    (adjustments.discountPaise ?? 0);
  const grandTotal = subtotal + netAdj;
  if (grandTotal <= 0) throw new Error('Grand total must be positive.');

  let finalShares: Record<string, number>;
  if (netAdj === 0) {
    finalShares = Object.fromEntries(Object.entries(itemSubtotals).filter(([, v]) => v > 0));
  } else if (netAdj > 0) {
    const extra = allocateProportionalPaise(netAdj, itemSubtotals);
    finalShares = Object.fromEntries(
      Object.keys(itemSubtotals)
        .sort()
        .map((id) => [id, (itemSubtotals[id] ?? 0) + (extra[id] ?? 0)])
        .filter(([, v]) => (v as number) > 0)
    );
  } else {
    const discount = allocateProportionalPaise(-netAdj, itemSubtotals);
    const rem: Record<string, number> = {};
    for (const id of Object.keys(itemSubtotals).sort()) {
      rem[id] = Math.max(0, (itemSubtotals[id] ?? 0) - (discount[id] ?? 0));
    }
    let diff = Object.values(rem).reduce((a, b) => a + b, 0) - grandTotal;
    const ids = Object.keys(rem).sort();
    while (diff > 0) {
      let changed = false;
      for (const id of ids) {
        if (rem[id] > 0 && diff > 0) {
          rem[id] -= 1;
          diff -= 1;
          changed = true;
        }
      }
      if (!changed) break;
    }
    finalShares = Object.fromEntries(Object.entries(rem).filter(([, v]) => v > 0));
  }

  return { subtotalPaise: subtotal, netAdjustmentPaise: netAdj, grandTotalPaise: grandTotal, finalShares };
}

export function formatPaiseToRupees(paise: number): string {
  const sign = paise < 0 ? '-' : '';
  const absVal = Math.abs(Math.trunc(paise));
  const whole = Math.floor(absVal / 100);
  const frac = absVal % 100;
  const formattedWhole = whole.toLocaleString('en-IN');
  return frac === 0
    ? `${sign}₹${formattedWhole}`
    : `${sign}₹${formattedWhole}.${String(frac).padStart(2, '0')}`;
}

export function computeExpensePairwiseEdges(
  expense: ExpenseRecord
): Array<{ debtorId: string; creditorId: string; amountPaise: number }> {
  const contribs = expense.payerContributions ?? {};
  const positivePayers = Object.entries(contribs).filter(([, amt]) => amt > 0);
  if (positivePayers.length <= 1) {
    const solePayer = positivePayers[0]?.[0] ?? expense.payerId;
    return Object.entries(expense.participantShares)
      .filter(([uid, share]) => uid !== solePayer && share > 0)
      .sort(([a], [b]) => a.localeCompare(b))
      .map(([uid, share]) => ({ debtorId: uid, creditorId: solePayer, amountPaise: share }));
  }

  const payerMap = Object.fromEntries(positivePayers);
  const allIds = Array.from(
    new Set([...Object.keys(payerMap), ...Object.keys(expense.participantShares)])
  ).sort();
  const debtors: Array<{ id: string; amt: number }> = [];
  const creditors: Array<{ id: string; amt: number }> = [];

  for (const id of allIds) {
    const net = (payerMap[id] ?? 0) - (expense.participantShares[id] ?? 0);
    if (net < 0) debtors.push({ id, amt: -net });
    else if (net > 0) creditors.push({ id, amt: net });
  }

  const edges: Array<{ debtorId: string; creditorId: string; amountPaise: number }> = [];
  let di = 0;
  let ci = 0;
  while (di < debtors.length && ci < creditors.length) {
    const transfer = Math.min(debtors[di].amt, creditors[ci].amt);
    if (transfer > 0) {
      edges.push({ debtorId: debtors[di].id, creditorId: creditors[ci].id, amountPaise: transfer });
    }
    debtors[di].amt -= transfer;
    creditors[ci].amt -= transfer;
    if (debtors[di].amt === 0) di++;
    if (creditors[ci].amt === 0) ci++;
  }
  return edges;
}

export function computeBalances(
  members: Member[],
  signedInUserId: string,
  expenses: ExpenseRecord[],
  settlements: SettlementRecord[]
) {
  const netOwedToMe: Record<string, number> = {};
  members.forEach((m) => {
    if (m.id !== signedInUserId) netOwedToMe[m.id] = 0;
  });

  expenses.forEach((exp) => {
    for (const edge of computeExpensePairwiseEdges(exp)) {
      if (edge.creditorId === signedInUserId && edge.debtorId in netOwedToMe) {
        netOwedToMe[edge.debtorId] += edge.amountPaise;
      } else if (edge.debtorId === signedInUserId && edge.creditorId in netOwedToMe) {
        netOwedToMe[edge.creditorId] -= edge.amountPaise;
      }
    }
  });

  settlements.forEach((s) => {
    if (s.status !== 'CONFIRMED') return;
    if (s.fromUserId === signedInUserId && s.toUserId in netOwedToMe) {
      netOwedToMe[s.toUserId] += s.amountPaise;
    } else if (s.toUserId === signedInUserId && s.fromUserId in netOwedToMe) {
      netOwedToMe[s.fromUserId] -= s.amountPaise;
    }
  });

  const memberById = new Map(members.map((m) => [m.id, m]));
  const youOwe: Array<{ member: Member; amountPaise: number }> = [];
  const owedToYou: Array<{ member: Member; amountPaise: number }> = [];

  Object.entries(netOwedToMe).forEach(([uid, net]) => {
    const m = memberById.get(uid);
    if (!m) return;
    if (net < 0) youOwe.push({ member: m, amountPaise: -net });
    if (net > 0) owedToYou.push({ member: m, amountPaise: net });
  });

  const pendingSettlements = settlements.filter(
    (s) =>
      s.status === 'AWAITING_CONFIRMATION' &&
      (s.fromUserId === signedInUserId || s.toUserId === signedInUserId)
  );

  // Group debt simplification
  const netAll: Record<string, number> = Object.fromEntries(members.map((m) => [m.id, 0]));
  expenses.forEach((exp) => {
    for (const edge of computeExpensePairwiseEdges(exp)) {
      if (edge.debtorId in netAll && edge.creditorId in netAll) {
        netAll[edge.debtorId] -= edge.amountPaise;
        netAll[edge.creditorId] += edge.amountPaise;
      }
    }
  });
  settlements.forEach((s) => {
    if (s.status !== 'CONFIRMED') return;
    if (s.fromUserId in netAll && s.toUserId in netAll) {
      netAll[s.fromUserId] += s.amountPaise;
      netAll[s.toUserId] -= s.amountPaise;
    }
  });

  const debtors = Object.entries(netAll)
    .filter(([, v]) => v < 0)
    .map(([id, v]) => ({ id, amt: -v }))
    .sort((a, b) => (b.amt !== a.amt ? b.amt - a.amt : a.id.localeCompare(b.id)));
  const creditors = Object.entries(netAll)
    .filter(([, v]) => v > 0)
    .map(([id, v]) => ({ id, amt: v }))
    .sort((a, b) => (b.amt !== a.amt ? b.amt - a.amt : a.id.localeCompare(b.id)));

  const simplifiedTransfers: Array<{ fromMember: Member; toMember: Member; amountPaise: number }> = [];
  let di = 0;
  let ci = 0;
  while (di < debtors.length && ci < creditors.length) {
    const transfer = Math.min(debtors[di].amt, creditors[ci].amt);
    const fm = memberById.get(debtors[di].id);
    const tm = memberById.get(creditors[ci].id);
    if (fm && tm && transfer > 0) {
      simplifiedTransfers.push({ fromMember: fm, toMember: tm, amountPaise: transfer });
    }
    debtors[di].amt -= transfer;
    creditors[ci].amt -= transfer;
    if (debtors[di].amt === 0) di++;
    if (creditors[ci].amt === 0) ci++;
  }

  return { youOwe, owedToYou, pendingSettlements, simplifiedTransfers };
}

export function dateRangeForPeriod(
  period: SpendingPeriod,
  offset: number,
  todayIso: string
): { startIso: string; endExclusiveIso: string; label: string } {
  const [y, m, d] = todayIso.split('-').map(Number);
  const base = new Date(Date.UTC(y, m - 1, d));

  if (period === 'DAY') {
    const start = new Date(base);
    start.setUTCDate(start.getUTCDate() + offset);
    const end = new Date(start);
    end.setUTCDate(end.getUTCDate() + 1);
    return {
      startIso: start.toISOString().slice(0, 10),
      endExclusiveIso: end.toISOString().slice(0, 10),
      label: offset === 0 ? 'Today' : offset === -1 ? 'Yesterday' : start.toISOString().slice(0, 10)
    };
  }

  if (period === 'WEEK') {
    const day = base.getUTCDay();
    const diffToMonday = day === 0 ? -6 : 1 - day;
    const start = new Date(base);
    start.setUTCDate(start.getUTCDate() + diffToMonday + offset * 7);
    const end = new Date(start);
    end.setUTCDate(end.getUTCDate() + 7);
    return {
      startIso: start.toISOString().slice(0, 10),
      endExclusiveIso: end.toISOString().slice(0, 10),
      label: offset === 0 ? 'This week' : `${start.toISOString().slice(0, 10)}`
    };
  }

  const start = new Date(Date.UTC(y, m - 1 + offset, 1));
  const end = new Date(Date.UTC(y, m + offset, 1));
  const label = start.toLocaleDateString('en-IN', { month: 'long', year: 'numeric', timeZone: 'UTC' });
  return {
    startIso: start.toISOString().slice(0, 10),
    endExclusiveIso: end.toISOString().slice(0, 10),
    label
  };
}

export function localTodayIso(timezone = 'Asia/Kolkata', now: Date = new Date()): string {
  try {
    return new Intl.DateTimeFormat('en-CA', {
      timeZone: timezone,
      year: 'numeric',
      month: '2-digit',
      day: '2-digit'
    }).format(now);
  } catch {
    return now.toISOString().slice(0, 10);
  }
}

export type ActivityItem =
  | { kind: 'purchase'; id: string; dateIso: string; createdAtMs: number; expense: ExpenseRecord }
  | { kind: 'repayment'; id: string; dateIso: string; createdAtMs: number; settlement: SettlementRecord };

export function sortActivityNewestFirst(
  expenses: ExpenseRecord[],
  settlements: SettlementRecord[],
  timezone = 'Asia/Kolkata'
): ActivityItem[] {
  const items: ActivityItem[] = [
    ...expenses.map((expense) => ({
      kind: 'purchase' as const,
      id: expense.id,
      dateIso: expense.purchaseDateIso,
      createdAtMs: Date.parse(expense.createdAt) || 0,
      expense
    })),
    ...settlements.map((settlement) => {
      const ms = Date.parse(settlement.createdAt) || 0;
      const d = Number.isFinite(ms) && ms > 0 ? new Date(ms) : new Date();
      return {
        kind: 'repayment' as const,
        id: settlement.id,
        dateIso: localTodayIso(timezone, d),
        createdAtMs: ms,
        settlement
      };
    })
  ];

  items.sort((a, b) => {
    if (a.dateIso !== b.dateIso) return b.dateIso.localeCompare(a.dateIso);
    if (a.createdAtMs !== b.createdAtMs) return b.createdAtMs - a.createdAtMs;
    return a.id.localeCompare(b.id);
  });

  return items;
}

export function formatMemberLabel(
  members: Member[],
  memberId: string,
  signedInUserId: string
): string {
  const found = members.find((m) => m.id === memberId);
  if (!found) return `Former member (${memberId.slice(0, 4)})`;
  return found.id === signedInUserId ? 'You' : found.displayName;
}

export interface ExpenseSaveAttempt {
  expenseId: string;
  clientOperationId: string;
}

export function createSaveAttempt(uuidGen: () => string = () => crypto.randomUUID()): ExpenseSaveAttempt {
  return {
    expenseId: uuidGen(),
    clientOperationId: uuidGen()
  };
}
