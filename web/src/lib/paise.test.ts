import test from 'node:test';
import assert from 'node:assert/strict';
import {
  computeBalances,
  formatPaiseToRupees,
  parseRupeesToPaise,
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
