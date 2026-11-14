import assert from "node:assert/strict";
import {setTimeout as pause} from "node:timers/promises";

const base = "http://127.0.0.1:" + (process.env.PORT || 8066);
async function post(action, data, expected = 200) {
  const res = await fetch(base + "/commands/accounts/" + action, {
    method: "POST", headers: {"Content-Type": "application/json"},
    body: JSON.stringify({currency: "MAD", ...data})
  });
  const text = await res.text();
  assert.equal(res.status, expected, action + " " + text);
  return text;
}
async function get(route) {
  const res = await fetch(base + route);
  assert.ok(res.ok);
  return res.json();
}
const accountId = await post("add", {initialBalance: 2750});
console.log(accountId);
for (let i = 0; i < 50; i++) {
  if ((await get("/query/accounts/all")).some(a => a.id === accountId && a.status === "ACTIVATED")) break;
  await pause(100);
}
const stream = await fetch(base + "/query/accounts/watch/" + accountId, {signal:AbortSignal.timeout(15000)});
assert.equal(stream.status, 200);
const reader = stream.body.getReader();
const next = async () => new TextDecoder().decode((await reader.read()).value);
assert.match(await next(), /ACTIVATED/);
await post("credit", {accountId, amount: 825});
assert.match(await next(), /CREDIT/);
await post("debit", {accountId, amount: 450});
assert.match(await next(), /DEBIT/);
await reader.cancel();
await post("debit", {accountId, amount: 4000}, 400);
await post("changeStatus", {accountId, status: "SUSPENDED"});
await post("credit", {accountId, amount: 50}, 400);
await post("changeStatus", {accountId, status: "ACTIVATED"});
const history = await get("/commands/event-store/" + accountId);
assert.deepEqual(history.map(e => e.event), ["Opened","Activated","Posted","Posted","Changed","Changed"]);
for (let i = 0; i < 50; i++) {
  const report = await get("/query/accounts/" + accountId + "/statement");
  if (report.transactions.length === 2 && report.account.status === "ACTIVATED") {
    assert.equal(report.account.balance, 3125);
    console.log("OK: SSE, 6 events, 2 transactions, 3125 MAD");
    break;
  }
  assert.ok(i < 49, "Projection timed out");
  await pause(100);
}

