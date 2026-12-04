export type SpendingPeriod = 'DAY' | 'WEEK' | 'MONTH';

export interface Member {
  id: string;
  displayName: string;
  email: string;
  sortOrder: number;
  upiId?: string | null;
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
  uniqueIds.sort();
  const count = uniqueIds.length;
  const base = Math.floor(totalPaise / count);
  const remainder = totalPaise % count;

  const shares: Record<string, number> = {};
  uniqueIds.forEach((id, index) => {
    shares[id] = base + (index < remainder ? 1 : 0);
  });
  return shares;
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
    if (exp.payerId === signedInUserId) {
      Object.entries(exp.participantShares).forEach(([uid, share]) => {
        if (uid !== signedInUserId && uid in netOwedToMe) {
          netOwedToMe[uid] += share;
        }
      });
    } else if (exp.payerId in netOwedToMe) {
      const myShare = exp.participantShares[signedInUserId] ?? 0;
      if (myShare > 0) {
        netOwedToMe[exp.payerId] -= myShare;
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

  return { youOwe, owedToYou, pendingSettlements };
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

/**
 * Sorts Activity newest first by purchase/effective date, then creation timestamp,
 * then stable record ID tie-breaker (matching Android LedgerCalculator).
 */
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
