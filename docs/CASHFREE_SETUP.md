# Cashfree Payments Evaluation & Setup Notes

## Why Personal UPI Settlement Works Without Cashfree Credentials

Standard **Cashfree Payment Gateway (PG)** checkout settles collected funds into a single registered **merchant bank account**, not directly between three roommates' personal UPI IDs. Treating a merchant checkout return as "money received by a roommate" would misrepresent actual fund movement.

For a private three-roommate household:
- **Primary supported flow (zero provider keys needed):** Sender views the recipient's saved UPI ID / receive QR, launches PhonePe or any installed UPI app via Android's system chooser (`upi://pay?...`) or copies the UPI ID, pays directly P2P, and taps **"I've paid"**. The settlement enters **`Awaiting confirmation`** until the actual recipient confirms **`Received`** (enforced server-side by `confirm_settlement_atomic`).

## Enabling Cashfree Automatic Verification (If Approved)

Automatic verification is only appropriate if you enable an approved **Cashfree Marketplace / Split / Verification** or **UPI Collect/Webhook** product where:
1. Payment orders are created **server-side** via a Supabase Edge Function holding `CASHFREE_CLIENT_SECRET` (never shipped inside the Android APK or web bundle).
2. Cashfree sends **signed webhooks** (`x-webhook-signature` verified with HMAC-SHA256 on the server).
3. The server matches `order_amount` (in paise), `currency == 'INR'`, `recipient`, and `client_operation_id` before transitioning `settlements.status` to `CONFIRMED` idempotently.
4. Until those server endpoints and credentials are provisioned, the Cashfree option stays disabled/unconfigured and personal UPI P2P + recipient confirmation remains the active settlement path.
