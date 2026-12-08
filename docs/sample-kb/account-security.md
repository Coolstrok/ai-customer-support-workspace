# Account security

## Password reset emails

Customers reset their password from the **Forgot password** link on the sign-in page. The email is sent within a minute, and the link is valid for **30 minutes**.

If the email does not arrive:

1. Ask the customer to check the spam or junk folder, and to search for emails from `no-reply@example.com`.
2. Confirm that they are using the email address on the account. Many customers have several addresses.
3. Company email systems sometimes block automated messages. Ask them to allow our sender, or try a personal address.
4. At most **5 reset emails per hour** are sent for one account; further requests are silently dropped. Ask the customer to wait an hour before trying again.

Agents can never see or set a customer's password. If none of the steps above work, an agent can send a reset link from the account panel after confirming the customer's identity (see "Verifying identity").

## Locked accounts

An account is locked for **30 minutes** after 10 failed sign-in attempts. It is also locked when a sign-in comes from an unusual country or device, which often happens while travelling. In that case the customer receives an email with an **Unlock** link that confirms the sign-in was theirs.

If the unlock email does not arrive, verify the customer's identity, then unlock the account from the account panel. If the customer did **not** recognize the sign-in, do not unlock it: reset the password, sign out all sessions and escalate to the security team (see the escalation guidelines).

## Two-factor authentication codes

Six-digit codes from an authenticator app depend on the phone's clock. If codes are rejected, the most common cause is a clock that is out of sync:

- **Android (Google Authenticator):** Settings → Time correction for codes → Sync now.
- **iPhone:** Settings → General → Date & Time → Set Automatically.

Each code is valid for 30 seconds, so the customer should enter it quickly. If the customer has lost the phone, they can sign in with one of their **recovery codes**. Each recovery code works once. If they have no recovery codes left, two-factor authentication can only be removed after identity verification and a 24-hour waiting period. This protects the account if the email account was compromised too.

## Verifying identity

Before an agent changes sign-in settings on a customer's behalf, the customer must confirm **two** of the following: the billing address, the last four digits of the payment card, the date of their last order, or the amount of their last invoice. Never ask for a full card number or a password.
