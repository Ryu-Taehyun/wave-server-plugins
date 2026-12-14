// Run: npm test  (node strips the types; no test framework needed)
import assert from "node:assert/strict";
import { monthGrid, occurrences } from "./calendar.ts";

const g = monthGrid(new Date(2026, 11, 14)); // Dec 2026 starts on a Tuesday
assert.equal(g.length, 42);
assert.equal(g[0].getDay(), 1); // Monday
assert.deepEqual([g[0].getMonth(), g[0].getDate()], [10, 30]);
assert.deepEqual([g[1].getMonth(), g[1].getDate()], [11, 1]);

const today = new Date(2026, 11, 14); // Monday
const wkday = { schedule: "daily" as const, at_time: "05:30", days: 31, run_at: null };
assert.equal(occurrences(wkday, new Date(2026, 11, 14), today).length, 1);
assert.equal(new Date(occurrences(wkday, new Date(2026, 11, 14), today)[0] * 1000).getHours(), 5);
assert.equal(occurrences(wkday, new Date(2026, 11, 19), today).length, 0); // Saturday
assert.equal(occurrences(wkday, new Date(2026, 11, 11), today).length, 0); // past day

const at = new Date(2026, 11, 20, 23, 59).getTime() / 1000;
const once = { schedule: "once" as const, at_time: null, days: 0, run_at: at };
assert.equal(occurrences(once, new Date(2026, 11, 20), today)[0], at);
assert.equal(occurrences(once, new Date(2026, 11, 21), today).length, 0);
assert.equal(occurrences({ ...once, schedule: "interval" }, new Date(2026, 11, 20), today).length, 0);
console.log("calendar ok");
