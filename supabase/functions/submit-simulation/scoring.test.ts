// Runs under Node 22.6+ (`node --test supabase/functions/submit-simulation/scoring.test.ts`)
// and Deno (`deno test`).
import { test } from "node:test";
import assert from "node:assert/strict";
import { type Rubric, type SimEvent, scoreAttempt, validateEvents } from "./scoring.ts";

const rubric: Rubric = {
  global: { sign_log_before_evidence: 2, submit_report: 1 },
  evidence: {
    cartridge_case: { collect_tool: "hand", package_tools: ["paper_bag", "plastic_bag"] },
    bloodstain: { collect_tool: "swab_kit", package_tools: ["paper_bag"] },
  },
  step_points: { marker: 1, photograph: 1, photograph_scale: 1, collect: 2, package: 2 },
  order: ["marker", "photograph", "photograph_scale", "collect", "package"],
  penalties: { no_gloves: 3, wrong_tool: 2, wrong_package: 2, out_of_order: 1 },
  pass_ratio: 0.7,
};
const manifest = [{ id: "ev_1", type: "cartridge_case" }, { id: "ev_2", type: "bloodstain" }];

function seq(actions: Array<[string, string?, string?]>): SimEvent[] {
  return actions.map(([action, evidence_id, tool], i) => ({ seq: i + 1, action, evidence_id, tool }));
}

const perfect = seq([
  ["sign_log"], ["don_gloves"],
  ["marker", "ev_1"], ["photograph", "ev_1"], ["photograph_scale", "ev_1"], ["collect", "ev_1", "hand"], ["package", "ev_1", "paper_bag"],
  ["marker", "ev_2"], ["photograph", "ev_2"], ["photograph_scale", "ev_2"], ["collect", "ev_2", "swab_kit"], ["package", "ev_2", "paper_bag"],
  ["submit_report"],
]);

test("perfect run earns full marks", () => {
  const r = scoreAttempt(perfect, manifest, rubric);
  assert.equal(r.max_score, 3 + 7 * 2);
  assert.equal(r.score, r.max_score);
  assert.equal(r.passed, true);
  assert.deepEqual(r.global_issues, []);
  assert.ok(r.evidence.every((e) => e.issues.length === 0 && !e.contaminated));
});

test("collecting without gloves is penalised and flagged as contamination", () => {
  const events = perfect.filter((e) => e.action !== "don_gloves").map((e, i) => ({ ...e, seq: i + 1 }));
  const r = scoreAttempt(events, manifest, rubric);
  assert.equal(r.score, r.max_score - 3 * 2);
  assert.ok(r.evidence.every((e) => e.contaminated));
});

test("bloodstain in plastic is wrong packaging", () => {
  const events = perfect.map((e) => (e.action === "package" && e.evidence_id === "ev_2" ? { ...e, tool: "plastic_bag" } : e));
  const r = scoreAttempt(events, manifest, rubric);
  const blood = r.evidence.find((e) => e.evidence_id === "ev_2")!;
  assert.equal(blood.earned, 7 - 2 - 2);
  assert.ok(blood.issues.some((i) => i.includes("unsuitable container")));
});

test("collecting before photographing is out of order", () => {
  const events = seq([
    ["sign_log"], ["don_gloves"],
    ["marker", "ev_1"], ["collect", "ev_1", "hand"], ["photograph", "ev_1"], ["photograph_scale", "ev_1"], ["package", "ev_1", "paper_bag"],
    ["submit_report"],
  ]);
  const r = scoreAttempt(events, [manifest[0]], rubric);
  const item = r.evidence[0];
  assert.equal(item.earned, 7 - 2); // two order violations: collect before photograph and before scale photo
});

test("signing the log late loses the security points", () => {
  const events = seq([["don_gloves"], ["marker", "ev_1"], ["sign_log"], ["submit_report"]]);
  const r = scoreAttempt(events, [manifest[0]], rubric);
  assert.ok(r.global_issues[0].includes("after evidence"));
});

test("score never goes negative", () => {
  const events = seq([["collect", "ev_1", "forceps"], ["package", "ev_1", "envelope"]]);
  const r = scoreAttempt(events, [manifest[0]], rubric);
  assert.equal(r.score, 0);
});

test("validation rejects unknown evidence, bad ordering and unknown actions", () => {
  assert.throws(() => validateEvents([{ seq: 1, action: "marker", evidence_id: "ev_9" }], manifest));
  assert.throws(() => validateEvents([{ seq: 2, action: "sign_log" }, { seq: 1, action: "sign_log" }], manifest));
  assert.throws(() => validateEvents([{ seq: 1, action: "teleport" }], manifest));
  assert.throws(() => validateEvents([{ seq: 1, action: "collect" }], manifest));
  assert.equal(validateEvents(perfect, manifest).length, perfect.length);
});

test("validation rejects events that cannot be stored and accepts Android timestamps", () => {
  const event = { seq: 1, action: "sign_log" };
  assert.throws(() => validateEvents([null], manifest), /invalid event/);
  assert.throws(() => validateEvents([{ ...event, seq: 2_147_483_648 }], manifest), /32-bit/);
  assert.throws(() => validateEvents([{ ...event, payload: [] }], manifest), /invalid event payload/);
  assert.throws(() => validateEvents([{ ...event, client_ts: "yesterday" }], manifest), /invalid event timestamp/);
  const [saved] = validateEvents([{ ...event, client_ts: "2026-12-12T01:02:03.123456789Z" }], manifest);
  assert.equal(saved.client_ts, "2026-12-12T01:02:03.123Z");
});

// ---------------------------------------------------------------- professor cases: conclusion
import { CASE_RUBRIC, RED_HERRINGS, scoreConclusion } from "./scoring.ts";

const caseManifest = [
  { id: "ev_1", type: "tool_mark" },
  { id: "ev_2", type: "broken_glass" },
  { id: "ev_3", type: "latent_print" },
];
const conclude = (caseType: string, evidence: string[]): SimEvent =>
  ({ seq: 99, action: "conclude", payload: { case_type: caseType, evidence, open_questions: "Lab comparison of the marks is still needed." } });

test("conclusion: right type and only the key evidence earns full marks", () => {
  const r = scoreConclusion([conclude("burglary", ["ev_1", "ev_2"])], caseManifest, "burglary");
  assert.equal(r.type_correct, true);
  assert.equal(r.supporting_possible, 2);
  assert.equal(r.earned, r.possible);
  assert.deepEqual(r.notes, []);
});

test("conclusion: wrong type scores only supporting evidence; wrong picks cancel right ones", () => {
  const r = scoreConclusion([conclude("theft", ["ev_1", "ev_3"])], caseManifest, "burglary");
  assert.equal(r.type_correct, false);
  assert.equal(r.supporting_correct, 1);
  assert.equal(r.supporting_wrong, 1);
  assert.equal(r.earned, 2); // only the two reasoning points: nothing collected contradicts it, open questions given
});

test("conclusion: missing conclude event earns nothing and says so", () => {
  const r = scoreConclusion([], caseManifest, "burglary");
  assert.equal(r.chosen_type, null);
  assert.equal(r.earned, 0);
  assert.ok(r.notes[0].includes("No conclusion"));
});

test("conclude events pass validation and case rubric covers new evidence types", () => {
  const ev = validateEvents([{ seq: 1, action: "conclude", payload: { case_type: "burglary", evidence: ["ev_1"] } }], caseManifest);
  assert.equal(ev[0].action, "conclude");
  for (const t of ["shoe_print", "tool_mark", "broken_glass", "knife", "firearm", "bullet", "blunt_weapon", "drug_packet", "digital_scale"]) {
    assert.ok(CASE_RUBRIC.evidence[t], t);
  }
});

test("conclusion: new case types (robbery, vandalism) have an answer key, and repeated items each count", () => {
  const robbery = [
    { id: "ev_1", type: "firearm" }, { id: "ev_2", type: "questioned_document" },
    { id: "ev_3", type: "shoe_print" }, { id: "ev_4", type: "shoe_print" },
  ];
  const r = scoreConclusion([conclude("robbery", ["ev_1", "ev_2"])], robbery, "robbery");
  assert.equal(r.type_correct, true);
  assert.equal(r.supporting_possible, 2);
  assert.equal(r.earned, r.possible);

  const vandalism = [
    { id: "ev_1", type: "broken_glass" }, { id: "ev_2", type: "blunt_weapon" },
    { id: "ev_3", type: "tool_mark" }, { id: "ev_4", type: "tool_mark" }, { id: "ev_5", type: "latent_print" },
  ];
  const v = scoreConclusion([conclude("vandalism", ["ev_1", "ev_2", "ev_3", "ev_4"])], vandalism, "vandalism");
  assert.equal(v.supporting_possible, 4);
  assert.equal(v.earned, v.possible);
  assert.deepEqual(v.notes, []);
});

/** A full professor-case run: scene photos first, then every item with fresh gloves, then handoff. */
function caseRun(items: Array<[string, string, string]>, opts: { handoffSeal?: (id: string) => string } = {}): SimEvent[] {
  const out: Array<[string, string?, string?]> = [["sign_log"], ["photograph_scene"], ["photograph_scene"], ["don_gloves"]];
  items.forEach(([id, collectTool, pack], i) => {
    if (i > 0) out.push(["change_gloves"]);
    out.push(["marker", id], ["photograph", id], ["photograph_scale", id], ["collect", id, collectTool], ["package", id, pack]);
  });
  const events = seq(out);
  let n = events.length;
  for (const [id] of items) {
    events.push({ seq: ++n, action: "handoff", evidence_id: id, payload: { recipient: "PO2 Reyes, evidence custodian", seal: opts.handoffSeal?.(id) ?? "intact" } });
  }
  events.push({ seq: ++n, action: "submit_report" });
  return events;
}

test("red herrings are never scored for procedure, whether processed or ignored", () => {
  const m = [{ id: "ev_1", type: "cartridge_case" }, { id: "ev_2", type: "coffee_mug" }];
  const base = caseRun([["ev_1", "hand", "paper_bag"]]);
  const ignored = scoreAttempt(base, m, CASE_RUBRIC);
  const extra: SimEvent[] = [
    ...seq([["change_gloves"], ["marker", "ev_2"], ["collect", "ev_2", "forceps"], ["package", "ev_2", "plastic_bag"]]),
    { seq: 5, action: "handoff", evidence_id: "ev_2", payload: { recipient: "PO2 Reyes", seal: "intact" } },
    { seq: 6, action: "submit_report" },
  ].map((e, i) => ({ ...e, seq: 100 + i }));
  const handled = scoreAttempt([...base.slice(0, -1), ...extra], m, CASE_RUBRIC);
  for (const r of [ignored, handled]) {
    assert.equal(r.max_score, 3 + 2 + 2 + 7);
    assert.equal(r.score, r.max_score);
    const h = r.evidence.find((e) => e.evidence_id === "ev_2")!;
    assert.equal(h.red_herring, true);
    assert.equal(h.possible, 0);
    assert.deepEqual(h.issues, []);
  }
});

test("conclusion: citing a red herring as proof costs a point and is explained", () => {
  const m = [{ id: "ev_1", type: "tool_mark" }, { id: "ev_2", type: "broken_glass" }, { id: "ev_3", type: "receipt" }];
  const clean = scoreConclusion([conclude("burglary", ["ev_1", "ev_2"])], m, "burglary");
  const misled = scoreConclusion([conclude("burglary", ["ev_1", "ev_2", "ev_3"])], m, "burglary");
  assert.equal(clean.earned, clean.possible);
  assert.equal(misled.red_herrings_cited, 1);
  assert.equal(misled.supporting_wrong, 0);
  assert.equal(misled.earned, clean.earned - 1);
  assert.ok(misled.notes.some((n) => n.includes("distractor")));
});

test("case rubric and answer key cover every evidence type added in 2026-11", () => {
  const added = ["cigarette_butt", "drinking_glass", "cell_phone", "wallet", "syringe", "pill_bottle", "crowbar", "screwdriver", "glove", "ski_mask",
    "rope", "magazine", "bloody_cloth", "shoe", "jewelry_box", "torn_fabric", "cash_bundle", "spray_can", "hammer", "brick"];
  for (const t of added) assert.ok(CASE_RUBRIC.evidence[t], t);
  assert.equal(RED_HERRINGS.length, 38);
  for (const t of RED_HERRINGS) assert.ok(!CASE_RUBRIC.evidence[t], `${t} must not be scored as evidence`);
  const r = scoreConclusion([conclude("robbery", ["ev_1"])], [{ id: "ev_1", type: "ski_mask" }], "robbery");
  assert.equal(r.supporting_correct, 1);
});

test("case rubric and answer key cover the second set of evidence added in 2026-11", () => {
  const added = ["duct_tape", "zip_ties", "bolt_cutters", "flashlight", "handbag", "broken_bottle", "brass_knuckles",
    "shotgun_shell", "ammo_box", "burnt_spoon", "glass_pipe", "paint_marker"];
  for (const t of added) assert.ok(CASE_RUBRIC.evidence[t], t);
  for (const t of ["stapler", "calculator", "lighter", "hand_sanitizer", "game_controller", "sticky_notes", "tape_measure", "flip_flop"]) {
    assert.ok(RED_HERRINGS.includes(t), t);
    assert.ok(!CASE_RUBRIC.evidence[t], `${t} must not be scored as evidence`);
  }
  const r = scoreConclusion([conclude("shooting", ["ev_1", "ev_2"])], [{ id: "ev_1", type: "shotgun_shell" }, { id: "ev_2", type: "ammo_box" }], "shooting");
  assert.equal(r.supporting_correct, 2);
  assert.equal(r.earned, r.possible);
});

// ---------------------------------------------------------------- 2026-12: scene, gloves, handoff, reasoning
import { INSUFFICIENT, sealCondition } from "./scoring.ts";

const burglary = [{ id: "ev_1", type: "tool_mark" }, { id: "ev_2", type: "broken_glass" }];

test("a full professor-case run with scene photos, glove changes and handoff earns full procedure marks", () => {
  const r = scoreAttempt(caseRun([["ev_1", "casting_kit", "evidence_box"], ["ev_2", "forceps", "evidence_box"]]), burglary, CASE_RUBRIC);
  assert.equal(r.max_score, 3 + 2 + 2 + 7 * 2);
  assert.equal(r.score, r.max_score);
  assert.deepEqual(r.global_issues, []);
});

test("scene photos only count before the first marker", () => {
  const events = caseRun([["ev_1", "casting_kit", "evidence_box"]], {}).filter((e) => e.action !== "photograph_scene");
  const late = [...events.slice(0, -1), { seq: 500, action: "photograph_scene" }, { seq: 501, action: "photograph_scene" }, { seq: 502, action: "submit_report" }];
  const r = scoreAttempt(late, [burglary[0]], CASE_RUBRIC);
  assert.equal(r.score, r.max_score - 2);
  assert.ok(r.global_issues.some((i) => i.includes("after markers")));
  const none = scoreAttempt(events, [burglary[0]], CASE_RUBRIC);
  assert.ok(none.global_issues.some((i) => i.includes("No overall photos")));
});

test("collecting a second item with the same gloves is a cross-contamination risk", () => {
  const same = caseRun([["ev_1", "casting_kit", "evidence_box"], ["ev_2", "forceps", "evidence_box"]]).filter((e) => e.action !== "change_gloves");
  const r = scoreAttempt(same, burglary, CASE_RUBRIC);
  const second = r.evidence.find((e) => e.evidence_id === "ev_2")!;
  assert.equal(second.contaminated, true);
  assert.equal(second.earned, 7 - 1);
  assert.ok(second.issues[0].includes("same gloves used for item 1"));
  assert.equal(r.evidence.find((e) => e.evidence_id === "ev_1")!.contaminated, false);
  // Taking gloves off and putting a new pair on also counts as a change.
  const swapped = same.flatMap((e) => (e.action === "marker" && e.evidence_id === "ev_2"
    ? [{ ...e, seq: e.seq - 0.6, action: "remove_gloves", evidence_id: undefined }, { ...e, seq: e.seq - 0.3, action: "don_gloves", evidence_id: undefined }, e]
    : [e]));
  assert.equal(scoreAttempt(swapped, burglary, CASE_RUBRIC).score, r.max_score);
});

test("a distractor documented and left in place keeps the student's note and costs nothing", () => {
  const m = [...burglary.slice(0, 1), { id: "ev_9", type: "coffee_mug" }];
  const events = caseRun([["ev_1", "casting_kit", "evidence_box"]]);
  events.splice(3, 0, { seq: 3.5, action: "photograph", evidence_id: "ev_9" },
    { seq: 3.6, action: "leave_in_place", evidence_id: "ev_9", payload: { note: "Possible connection, relevance uncertain." } });
  const r = scoreAttempt(events, m, CASE_RUBRIC);
  const mug = r.evidence.find((e) => e.evidence_id === "ev_9")!;
  assert.equal(mug.left_in_place, true);
  assert.equal(mug.note, "Possible connection, relevance uncertain.");
  assert.equal(r.score, r.max_score);
});

test("leaving a relevant item in place loses its collection marks and says why", () => {
  const events = caseRun([["ev_1", "casting_kit", "evidence_box"]]);
  events.splice(5, 0, { seq: 5.5, action: "marker", evidence_id: "ev_2" }, { seq: 5.6, action: "photograph", evidence_id: "ev_2" },
    { seq: 5.7, action: "leave_in_place", evidence_id: "ev_2", payload: { note: "Probably old damage." } });
  const r = scoreAttempt(events, burglary, CASE_RUBRIC);
  const glass = r.evidence.find((e) => e.evidence_id === "ev_2")!;
  assert.equal(glass.left_in_place, true);
  assert.ok(glass.issues[0].includes("should have been collected"));
  assert.ok(!glass.issues.some((i) => i.includes("Missing collection")));
  assert.equal(glass.earned, 1 + 1);
});

test("handoff needs a named recipient and a correctly checked seal", () => {
  assert.equal(sealCondition(CASE_RUBRIC.evidence.knife, "paper_bag"), "damaged");
  assert.equal(sealCondition(CASE_RUBRIC.evidence.knife, "evidence_box"), "intact");
  assert.equal(sealCondition(CASE_RUBRIC.evidence.bloodstain, "paper_bag"), "intact");
  const knife = [{ id: "ev_1", type: "knife" }];
  const ok = scoreAttempt(caseRun([["ev_1", "hand", "paper_bag"]], { handoffSeal: () => "damaged" }), knife, CASE_RUBRIC);
  assert.ok(!ok.global_issues.some((i) => i.includes("seal")));
  const missed = scoreAttempt(caseRun([["ev_1", "hand", "paper_bag"]]), knife, CASE_RUBRIC);
  assert.equal(missed.score, ok.score - 1);
  assert.ok(missed.global_issues.some((i) => i.includes("seal condition")));
  const noHandoff = caseRun([["ev_1", "hand", "evidence_box"]]).filter((e) => e.action !== "handoff");
  const nh = scoreAttempt(noHandoff, knife, CASE_RUBRIC);
  assert.equal(nh.score, nh.max_score - 2);
  assert.ok(nh.global_issues.some((i) => i.includes("not handed over")));
});

const reasoned = (caseType: string, reasoning: Array<[string, string]>, open = ""): SimEvent =>
  ({ seq: 999, action: "conclude", payload: { case_type: caseType, reasoning: reasoning.map(([evidence_id, relation]) => ({ evidence_id, relation })), open_questions: open } });
const collectAll = (ids: string[]): SimEvent[] => ids.map((id, i) => ({ seq: 10 + i, action: "collect", evidence_id: id, tool: "hand" }));

test("insufficient evidence earns partial credit only when nothing collected shows what happened", () => {
  const m = [{ id: "ev_1", type: "tool_mark" }, { id: "ev_3", type: "latent_print" }];
  const honest = scoreConclusion([...collectAll(["ev_3"]), reasoned(INSUFFICIENT, [["ev_3", "uncertain"]])], m, "burglary");
  assert.equal(honest.insufficient, true);
  assert.equal(honest.earned, 2 + 1 + 1);
  assert.ok(honest.notes[0].includes("fair call"));
  const overcautious = scoreConclusion([...collectAll(["ev_1", "ev_3"]), reasoned(INSUFFICIENT, [["ev_3", "uncertain"]])], m, "burglary");
  assert.equal(overcautious.earned, 0 + 1 + 1);
  assert.ok(overcautious.notes[0].includes("sufficient to conclude"));
});

test("reasoning: evidence that doesn't fit must be weighed, and open questions stated", () => {
  const m = [{ id: "ev_1", type: "tool_mark" }, { id: "ev_2", type: "broken_glass" }, { id: "ev_3", type: "latent_print" }];
  const evs = collectAll(["ev_1", "ev_2", "ev_3"]);
  const best = scoreConclusion([...evs, reasoned("burglary", [["ev_1", "supports"], ["ev_2", "supports"], ["ev_3", "uncertain"]])], m, "burglary");
  assert.equal(best.earned, best.possible);
  assert.equal(best.alternatives_point, 1);
  assert.equal(best.confirmation_point, 1);
  const overclaim = scoreConclusion([...evs, reasoned("burglary", [["ev_1", "supports"], ["ev_2", "supports"], ["ev_3", "supports"]])], m, "burglary");
  assert.equal(overclaim.supporting_wrong, 1);
  assert.equal(overclaim.alternatives_point, 0);
  assert.equal(overclaim.confirmation_point, 0);
  assert.equal(overclaim.earned, best.earned - 1 - 1 - 1);
  const openOnly = scoreConclusion([...evs, reasoned("burglary", [["ev_1", "supports"], ["ev_2", "supports"]], "Compare the print with the occupants.")], m, "burglary");
  assert.equal(openOnly.confirmation_point, 1);
  assert.equal(openOnly.alternatives_point, 0);
  const dismissed = scoreConclusion([...evs, reasoned("burglary", [["ev_1", "contradicts"], ["ev_2", "supports"], ["ev_3", "uncertain"]])], m, "burglary");
  assert.equal(dismissed.alternatives_point, 0);
});

test("item roles are revealed after grading: key, relevant and distractor", () => {
  const m = [{ id: "ev_1", type: "tool_mark" }, { id: "ev_3", type: "latent_print" }, { id: "ev_9", type: "coffee_mug" }];
  const r = scoreConclusion([...collectAll(["ev_1"]), { seq: 50, action: "leave_in_place", evidence_id: "ev_9", payload: {} },
    reasoned("burglary", [["ev_1", "supports"]], "Lab comparison of the tool mark.")], m, "burglary");
  const role = (id: string) => r.item_roles.find((x) => x.evidence_id === id)!;
  assert.equal(role("ev_1").role, "key");
  assert.equal(role("ev_1").relation, "supports");
  assert.equal(role("ev_3").role, "relevant");
  assert.equal(role("ev_3").handled, "untouched");
  assert.ok(role("ev_3").explanation.includes("should have been collected"));
  assert.equal(role("ev_9").role, "distractor");
  assert.equal(role("ev_9").handled, "left");
  assert.ok(role("ev_9").explanation.includes("leaving it in place was enough"));
});

test("new actions validate: handoff and leave_in_place need an item, scene photos don't", () => {
  assert.throws(() => validateEvents([{ seq: 1, action: "handoff" }], burglary));
  assert.throws(() => validateEvents([{ seq: 1, action: "leave_in_place" }], burglary));
  assert.throws(() => validateEvents([{ seq: 1, action: "conclude", payload: { note: "x".repeat(5000) } }], burglary));
  const ok = validateEvents([{ seq: 1, action: "photograph_scene" }, { seq: 2, action: "change_gloves" },
    { seq: 3, action: "handoff", evidence_id: "ev_1", payload: { recipient: "Custodian", seal: "intact" } }], burglary);
  assert.equal(ok.length, 3);
});

test("murder, rape, kidnapping and poisoning: the two key items prove the type", () => {
  const keys: Record<string, [string, string]> = {
    murder: ["knife", "questioned_document"], rape: ["torn_fabric", "hair_fiber"],
    kidnapping: ["zip_ties", "duct_tape"], poisoning: ["drinking_glass", "pill_bottle"],
  };
  for (const [type, [a, b]] of Object.entries(keys)) {
    const m = [{ id: "ev_1", type: a }, { id: "ev_2", type: b }];
    const r = scoreConclusion([conclude(type, ["ev_1", "ev_2"])], m, type);
    assert.equal(r.type_correct, true, type);
    assert.equal(r.earned, r.possible, type);
    assert.ok(r.item_roles.every((i) => i.role === "key"), type);
  }
  const homicide = scoreConclusion([conclude("homicide", ["ev_1"])],
    [{ id: "ev_1", type: "knife" }, { id: "ev_2", type: "questioned_document" }], "murder");
  assert.equal(homicide.type_correct, false);
  assert.ok(homicide.notes.some((n) => n.includes("points to murder, not homicide")));
});
