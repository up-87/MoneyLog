# Receipts, the Log apps' federation, and spending on visits

Date: 2026-12-07. Covers MoneyLog, PlaceLog and MediaLog. Nothing is deployed yet; databases may be reset.

## Intent

- Typing in a receipt is tedious; photographing it should fill in the entry.
- Money spent on a day out belongs to the visit in PlaceLog as much as to MoneyLog, but must be
  kept once, in MoneyLog.
- The three Log apps of one operator should behave as one service: one account, usable in each.

## 1. Receipts (MoneyLog)

- The entry dialog gets "Scan receipt": camera or photo. Recognition runs **in the browser** with
  Tesseract (German and English), its program and language files served by MoneyLog itself and
  loaded only when scanning. **The photo never leaves the device**; it is not stored either.
- From the text: the **total** (the amount next to SUMME/TOTAL/GESAMT/ZU ZAHLEN…, else the largest
  amount), the **date**, the **store name** (first lines of letters), and hints for linking: a
  postal code and the country. The dialog is filled in for checking; nothing is saved on its own.
  The store name is matched against the account's payees.
- One receipt is one entry. No line items, no splitting (vision models were refused: photos must
  not leave the operator's machines, and plain OCR cannot split reliably).

## 2. Federation (all three apps)

Replaces the pairwise "sister app" (PlaceLog ↔ MediaLog, `docs/medialog-sync.md` in PlaceLog).

- Each app lists its **members**: name, internal URL, public URL; one **key** for the federation;
  its own internal port (MediaLog 9080, PlaceLog 9081, MoneyLog 9082, so all run side by side). Config `<app>.federation` replaces `<app>.peer`.
- Signatures name sender **and** receiver (`"PlaceLog>MoneyLog"` as the signed sender), so a
  request cannot be replayed at a third app.
- **One account everywhere, automatically.** Every account but the administrator exists in every
  member with the **same id**. Once its address is confirmed, an account is sent to each member
  (`ACCOUNT_CREATED`); a member that joins later, or was reset, gets every account at start
  (backfill). Status per account and member; a member that refuses (name or address taken by
  another account there) is recorded and shown to the administrator, as today.
- Name, address, password hash, language and profile changes go to every member; field versions
  are kept per member, as today.
- **Deleting an account deletes it everywhere**, also when a moderator deletes it (otherwise the
  backfill would bring it back).
- Usernames are one namespace: a name is claimed at every reachable member before it is given out;
  unreachable members get the claim through their queue (clashes are logged, as today).
- Terms: published, withdrawn, languages and acceptances go to all members; "shared terms" means
  every member has the same version in force.
- Outbox and inbox per member: one member being down only delays its own events.
- **Removed** (no longer needed with automatic accounts): the "also create an account in …"
  checkbox, linking existing accounts and choosing which leads, signing in with another app's
  account, unlinking. The account settings show the apps the account exists in, with links.
- `/public/peer` keeps its fields for LogLib and adds `members` (name, url, terms and privacy URL);
  the apps name all members in the terms' `{services}`.
- The code stays in each app's `peer` package (identical apart from names); moving it into LogLib
  needs a LogLib release and is left for later.

## 3. Spending on visits (MoneyLog ↔ PlaceLog)

- A MoneyLog entry may carry `visit_id`: the id of a PlaceLog visit, nothing else. PlaceLog stores
  nothing about money.
- MoneyLog asks PlaceLog over the federation (`GET /peer/places/visits?account=&day=`) for the
  account's visits on a day: id, status (active or not), place name, town, country. (PlaceLog keeps no
  postal codes; the receipt's town, the word after its postal code, is compared instead.)
- **Automatic link:** in the entry dialog, a visit running on the entry's day is preselected unless
  the receipt contradicts it (its town or country differs from the place's, or it names another
  place of that day). Without a running visit, a visit of that day whose place or town the receipt
  names is suggested. The link can always be changed or
  removed; no visit is ever created from MoneyLog.
- PlaceLog's visit page shows the spending **per MoneyLog category** (name, colour, sum), read live
  from MoneyLog (`GET /peer/money/visits/{id}?account=&language=`); nothing when MoneyLog cannot
  be reached. A "Log spending" link opens MoneyLog's entry dialog for that visit
  (`<MoneyLog>/?log=visit&visit=<id>&day=<day>`), so receipts are scanned in one place.
- An entry whose visit was deleted keeps the id and just shows no visit.

## Order

1. Receipts in MoneyLog. 2. Federation in MoneyLog, then carried to PlaceLog and MediaLog. 3. The
spending link. Each with tests; the federation's tests replace the pairwise ones.
