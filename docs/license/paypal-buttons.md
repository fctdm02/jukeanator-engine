# PayPal buttons for the Order page

The Software table on `src/main/resources/static/order.html` uses PayPal hosted buttons: each form
posts `cmd=_s-xclick` and a `hosted_button_id`, and the price, item name and billing terms live in
PayPal, not in the page. The page currently holds the placeholders `TODO-LITE`, `TODO-PRO` and
`TODO-COMMERCIAL`.

## Creating the buttons

1. Log in to the PayPal **Business** account for Digital Jukebox Technologies, L.L.C.
2. Open PayPal Buttons (`https://www.paypal.com/buttons/`, also reachable from Pay & Get Paid).
   Use the classic saved-button flow, which produces a `hosted_button_id`. The newer "Pay Links"
   produce a URL instead and do not support subscriptions.
3. **Lite**: choose **Buy Now**.
   - Item name: JukeANator Lite License
   - Item ID: JKN-LITE
   - Price: 19.95 USD
   - Shipping: do not collect a shipping address; no tax or shipping charges.
   - Advanced: set the Return URL to the thank-you page (or `https://jukeanator.com/order.html`)
     and the Cancel URL to `https://jukeanator.com/order.html`.
   - Save the button and copy the `hosted_button_id` value from the generated code.
4. **Professional**: repeat step 3 with item name JukeANator Professional License, item ID
   JKN-PRO and price 49.95 USD.
5. **Commercial**: choose **Subscribe**.
   - Item name: JukeANator Commercial Subscription
   - Item ID: JKN-COMM-SUB
   - Billing amount: 199.95 USD, billing cycle 1 year, billed until the customer cancels.
   - No trial period. Same Return and Cancel URLs as above.
   - Save and copy the `hosted_button_id`.
6. Optional: an Instant Payment Notification (IPN) URL under Account Settings, Notifications. It is
   not needed while license keys are issued manually from `/admin/licenses.html`.

## Updating the website

Replace `TODO-LITE`, `TODO-PRO` and `TODO-COMMERCIAL` in `order.html` with the three new
`hosted_button_id` values, then remove the TODO comment above the table and deploy.

## Retiring the old buttons

After the new page is live, delete or deactivate these saved buttons in PayPal:

- `YF4RLCXEXNV88` (old Lite)
- `YL8PFCGZK9E2W` (old Professional)
- `A3P94QHHRAXTJ` (old Commercial Subscription, $549.95 per year)

Deleting a subscription button does not cancel existing subscribers; their recurring payments
continue under the old profile until they or DJT cancel them.

`SCVM9JKBEJXLG` (perpetual Commercial) is no longer on the website. Keep it only as a private link
for direct sales of the unadvertised perpetual Commercial license, and update its price if needed.
