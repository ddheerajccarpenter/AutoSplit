import test from 'node:test';
import assert from 'node:assert/strict';
import {
  computeBalances,
  computeItemisedSharesInPaise,
  createSaveAttempt,
  formatMemberLabel,
  formatPaiseToRupees,
  parseRupeesToPaise,
  sortActivityNewestFirst,
  splitByPercentagesInPaise,
  splitByWeightsInPaise,
  splitEquallyInPaise,
  type ExpenseRecord,
  type Member,
  type SettlementRecord
} from './paise.ts';

const members: Member[] = [
  { id: 'A', displayName: 'A', email: 'a@example.test', sortOrder: 0 },
  { id: 'B', displayName: 'B', email: 'b@example.test', sortOrder: 1 },
  { id: 'C', displayName: 'C', email: 'c@example.test', sortOrder: 2 }
];

test('splits ₹100 between 3 roommates deterministically as ₹33.34, ₹33.33, ₹33.33', () => {
  const shares = splitEquallyInPaise(10000, ['A', 'B', 'C']);
  assert.deepEqual(shares, { A: 3334, B: 3333, C: 3333 });
  assert.equal(Object.values(shares).reduce((a, b) => a + b, 0), 10000);
});

test('parses INR values and rejects invalid decimals', () => {
  assert.equal(parseRupeesToPaise('15'), 1500);
  assert.equal(parseRupeesToPaise('60.50'), 6050);
  assert.equal(parseRupeesToPaise('10.123'), null);
  assert.equal(parseRupeesToPaise('0'), null);
  assert.equal(formatPaiseToRupees(1650000), '₹16,500');
});

test('computes ₹15 3-way purchase, subset ₹60 purchase, and confirmed vs pending settlements', () => {
  const expenses: ExpenseRecord[] = [
    {
      id: 'e1',
      clientOperationId: 'op1',
      householdId: 'h1',
      description: 'Tea',
      amountPaise: 1500,
      payerId: 'A',
      recordedById: 'A',
      purchaseDateIso: '2026-12-04',
      participantShares: { A: 500, B: 500, C: 500 },
      version: 1,
      createdAt: '2026-12-04T06:00:00Z'
    }
  ];

  const aInitial = computeBalances(members, 'A', expenses, []);
  assert.equal(aInitial.owedToYou.reduce((s, i) => s + i.amountPaise, 0), 1000);

  // Pending settlement must not reduce balance
  const pending: SettlementRecord[] = [
    {
      id: 's1',
      clientOperationId: 'sop1',
      householdId: 'h1',
      fromUserId: 'B',
      toUserId: 'A',
      amountPaise: 500,
      status: 'AWAITING_CONFIRMATION',
      createdAt: '2026-12-04T06:05:00Z'
    }
  ];
  const aPending = computeBalances(members, 'A', expenses, pending);
  assert.equal(aPending.owedToYou.reduce((s, i) => s + i.amountPaise, 0), 1000);
  assert.equal(aPending.pendingSettlements.length, 1);

  // Confirmed clears B's ₹5; C still owes ₹5
  const confirmed: SettlementRecord[] = [{ ...pending[0], status: 'CONFIRMED' }];
  const aConfirmed = computeBalances(members, 'A', expenses, confirmed);
  assert.equal(aConfirmed.owedToYou.length, 1);
  assert.equal(aConfirmed.owedToYou[0].member.id, 'C');
  assert.equal(aConfirmed.owedToYou[0].amountPaise, 500);
});

test('sorts activity newest first by purchase date, creation time, then ID tie-breaker', () => {
  const expenses: ExpenseRecord[] = [
    {
      id: 'exp-b',
      clientOperationId: 'op-b',
      householdId: 'h1',
      description: 'Evening',
      amountPaise: 300,
      payerId: 'A',
      recordedById: 'A',
      purchaseDateIso: '2026-12-04',
      participantShares: { A: 300 },
      version: 1,
      createdAt: '2026-12-04T12:00:00Z'
    },
    {
      id: 'exp-a',
      clientOperationId: 'op-a',
      householdId: 'h1',
      description: 'Tie earlier ID',
      amountPaise: 300,
      payerId: 'A',
      recordedById: 'A',
      purchaseDateIso: '2026-12-04',
      participantShares: { A: 300 },
      version: 1,
      createdAt: '2026-12-04T12:00:00Z'
    },
    {
      id: 'exp-older',
      clientOperationId: 'op-older',
      householdId: 'h1',
      description: 'Yesterday',
      amountPaise: 500,
      payerId: 'B',
      recordedById: 'B',
      purchaseDateIso: '2026-12-03',
      participantShares: { A: 250, B: 250 },
      version: 1,
      createdAt: '2026-12-04T18:00:00Z'
    }
  ];

  const sorted = sortActivityNewestFirst(expenses, [], 'Asia/Kolkata');
  assert.deepEqual(sorted.map((x) => x.id), ['exp-a', 'exp-b', 'exp-older']);
});

test('preserves historical member label fallback and save attempt idempotency IDs', () => {
  assert.equal(formatMemberLabel(members, 'A', 'A'), 'You');
  assert.equal(formatMemberLabel(members, 'removed-9999', 'A'), 'Former member (remo)');
  let seq = 0;
  const attempt = createSaveAttempt(() => `uuid-${++seq}`);
  assert.deepEqual(attempt, { expenseId: 'uuid-1', clientOperationId: 'uuid-2' });
});

test('computes itemised multi-payer split (₹180 + ₹120 + ₹30 delivery, A pays ₹200, B pays ₹130 -> B owes A ₹2)', () => {
  const itemised = computeItemisedSharesInPaise(
    [
      { id: 'i1', name: 'Dish A', quantity: 1, lineTotalPaise: 18000, memberWeights: { A: 1 } },
      { id: 'i2', name: 'Dish B', quantity: 1, lineTotalPaise: 12000, memberWeights: { B: 1 } }
    ],
    { deliveryPaise: 3000 }
  );
  assert.equal(itemised.grandTotalPaise, 33000);
  assert.deepEqual(itemised.finalShares, { A: 19800, B: 13200 });

  const exp: ExpenseRecord = {
    id: 'e-item',
    clientOperationId: 'op-item',
    householdId: 'h1',
    description: 'Swiggy order',
    amountPaise: 33000,
    payerId: 'A',
    recordedById: 'A',
    purchaseDateIso: '2026-12-05',
    participantShares: itemised.finalShares,
    payerContributions: { A: 20000, B: 13000 },
    splitMode: 'ITEMISED',
    version: 1,
    createdAt: '2026-12-05T10:00:00Z'
  };
  const balB = computeBalances(members, 'B', [exp], []);
  assert.equal(balB.youOwe.length, 1);
  assert.equal(balB.youOwe[0].member.id, 'A');
  assert.equal(balB.youOwe[0].amountPaise, 200);
});

test('splits by percentage and weights consistently with exact integer sum', () => {
  const pct = splitByPercentagesInPaise(10000, { A: 3334, B: 3333, C: 3333 });
  assert.equal(Object.values(pct).reduce((a, b) => a + b, 0), 10000);
  const weighted = splitByWeightsInPaise(4000, { A: 200, B: 100, C: 100 });
  assert.deepEqual(weighted, { A: 2000, B: 1000, C: 1000 });
});
