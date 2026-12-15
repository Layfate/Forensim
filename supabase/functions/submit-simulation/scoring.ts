// Deterministic rubric evaluation for simulation attempts (plan section 5.3 ProcedureEvaluator,
// section 7.2: the server computes the score, never the client).

export type SimEvent = {
  seq: number;
  action: string;
  evidence_id?: string | null;
  tool?: string | null;
  payload?: Record<string, unknown>;
  client_ts?: string | null;
};

export type ManifestItem = { id: string; type: string };

export type Rubric = {
  global: {
    sign_log_before_evidence: number;
    submit_report: number;
    /** Overall photos of the scene as found, before any marker is placed (professor cases). */
    scene_photos?: number;
    /** Every packaged item handed over with recipient, time and seal condition (professor cases). */
    handoff?: number;
  };
  evidence: Record<string, { collect_tool: string; package_tools: string[] }>;
  step_points: Record<string, number>;
  order: string[];
  penalties: {
    no_gloves: number; wrong_tool: number; wrong_package: number; out_of_order: number;
    /** Collecting an item with the same gloves used to collect the previous one. */
    cross_contamination?: number;
  };
  pass_ratio: number;
  /** Item types that are red herrings: listed in feedback, but never scored. */
  red_herrings?: string[];
};

export type EvidenceFeedback = {
  evidence_id: string;
  type: string;
  earned: number;
  possible: number;
  steps_completed: string[];
  issues: string[];
  contaminated: boolean;
  red_herring?: boolean;
  /** Documented and deliberately left in place (with the student's note). */
  left_in_place?: boolean;
  note?: string | null;
};

export type ScoreResult = {
  score: number;
  max_score: number;
  passed: boolean;
  global_issues: string[];
  evidence: EvidenceFeedback[];
};

export const KNOWN_ACTIONS = new Set([
  "sign_log", "don_gloves", "remove_gloves", "change_gloves", "discover", "inspect",
  "photograph_scene", "marker", "photograph", "photograph_scale", "collect", "package", "leave_in_place", "handoff",
  "submit_report", "conclude",
]);

/** Actions that must name an item. */
const ITEM_ACTIONS = new Set(["marker", "photograph", "photograph_scale", "collect", "package", "leave_in_place", "handoff"]);

const EVIDENCE_STEPS = new Set(["marker", "photograph", "photograph_scale", "collect", "package"]);

const LABELS: Record<string, string> = {
  marker: "evidence marker", photograph: "photograph", photograph_scale: "scaled photograph",
  collect: "collection", package: "packaging",
};

/** Items needing a rigid container: in a bag, the blade or point cuts through and breaks the seal. */
export function sealCondition(rule: { package_tools: string[] } | undefined, packagingTool: string | null | undefined): "intact" | "damaged" {
  if (!rule || !packagingTool) return "intact";
  const rigidOnly = rule.package_tools.length > 0 && rule.package_tools.every((t) => t === "evidence_box");
  return rigidOnly && packagingTool !== "evidence_box" ? "damaged" : "intact";
}

function text(v: unknown, max = 200): string | null {
  return typeof v === "string" && v.trim() ? v.trim().slice(0, max) : null;
}

export function scoreAttempt(events: SimEvent[], manifest: ManifestItem[], rubric: Rubric): ScoreResult {
  const sorted = [...events].sort((a, b) => a.seq - b.seq);
  const globalIssues: string[] = [];
  let earned = 0;
  let max = rubric.global.sign_log_before_evidence + rubric.global.submit_report;

  // Scene log signed before touching any evidence.
  const firstLog = sorted.find((e) => e.action === "sign_log");
  const firstEvidenceAction = sorted.find((e) => EVIDENCE_STEPS.has(e.action));
  if (firstLog && (!firstEvidenceAction || firstLog.seq < firstEvidenceAction.seq)) {
    earned += rubric.global.sign_log_before_evidence;
  } else if (firstLog) {
    globalIssues.push("The scene entry log was signed after evidence had already been handled.");
  } else {
    globalIssues.push("The scene entry log was never signed.");
  }
  if (sorted.some((e) => e.action === "submit_report")) {
    earned += rubric.global.submit_report;
  } else {
    globalIssues.push("No case report was submitted.");
  }

  // The scene as found: overall photos before the first marker changes it.
  const scenePoints = rubric.global.scene_photos ?? 0;
  if (scenePoints > 0) {
    max += scenePoints;
    const firstMarker = sorted.find((e) => e.action === "marker");
    const sceneShots = sorted.filter((e) => e.action === "photograph_scene");
    const before = sceneShots.filter((e) => !firstMarker || e.seq < firstMarker.seq).length;
    if (before >= 2) earned += scenePoints;
    else if (before === 1) {
      earned += Math.floor(scenePoints / 2);
      globalIssues.push("Only one overall photo of the scene as found. Take overall photos from more than one side before placing markers.");
    } else if (sceneShots.length > 0) {
      globalIssues.push("Overall scene photos were taken after markers were placed. Photograph the scene as found first, then add markers.");
    } else {
      globalIssues.push("No overall photos of the scene. Photograph the whole scene as found before placing markers.");
    }
  }

  // Replay glove state alongside events. Each new pair (put on, or changed) gets a number, so a
  // collection with the pair that already handled another item is a cross-contamination risk.
  const glovesAt = new Map<number, boolean>();
  const pairAt = new Map<number, number>();
  let gloves = false;
  let pair = 0;
  for (const e of sorted) {
    if (e.action === "don_gloves" || e.action === "change_gloves") { gloves = true; pair++; }
    if (e.action === "remove_gloves") gloves = false;
    glovesAt.set(e.seq, gloves);
    pairAt.set(e.seq, gloves ? pair : 0);
  }
  const markerOf = new Map<string, number>();
  for (const e of sorted) if (e.action === "marker" && e.evidence_id && !markerOf.has(e.evidence_id)) markerOf.set(e.evidence_id, markerOf.size + 1);
  const nameOf = (id: string) => (markerOf.has(id) ? `item ${markerOf.get(id)}` : "another item");
  const firstCollects = new Map<string, SimEvent>();
  for (const e of sorted) if (e.action === "collect" && e.evidence_id && !firstCollects.has(e.evidence_id)) firstCollects.set(e.evidence_id, e);
  const collectOrder = [...firstCollects.values()].sort((a, b) => a.seq - b.seq);
  /** The item collected just before [e] with the same pair of gloves, if any. */
  const sharedGloves = (e: SimEvent): string | null => {
    const p = pairAt.get(e.seq) ?? 0;
    if (p === 0) return null;
    const prev = collectOrder.filter((c) => c.seq < e.seq).pop();
    return prev && (pairAt.get(prev.seq) ?? 0) === p ? prev.evidence_id ?? null : null;
  };
  const leftNote = new Map<string, string | null>();
  for (const e of sorted) if (e.action === "leave_in_place" && e.evidence_id) leftNote.set(e.evidence_id, text(e.payload?.note));

  const perStepTotal = rubric.order.reduce((sum, step) => sum + (rubric.step_points[step] ?? 0), 0);
  const evidenceFeedback: EvidenceFeedback[] = [];
  const herrings = new Set(rubric.red_herrings ?? []);

  for (const item of manifest) {
    // Red herrings: processing one (or not) earns and costs nothing. Only citing it as proof in
    // the conclusion is penalised (scoreConclusion).
    if (herrings.has(item.type)) {
      const done = rubric.order.filter((step) => sorted.some((e) => e.evidence_id === item.id && e.action === step));
      const left = leftNote.has(item.id) && !firstCollects.has(item.id);
      evidenceFeedback.push({
        evidence_id: item.id, type: item.type, earned: 0, possible: 0, steps_completed: done, issues: [], contaminated: false, red_herring: true,
        left_in_place: left, note: left ? leftNote.get(item.id) ?? null : null,
      });
      continue;
    }
    max += perStepTotal;
    const rule = rubric.evidence[item.type];
    const mine = sorted.filter((e) => e.evidence_id === item.id && EVIDENCE_STEPS.has(e.action));
    const first = new Map<string, SimEvent>();
    for (const e of mine) if (!first.has(e.action)) first.set(e.action, e);

    const issues: string[] = [];
    let itemEarned = 0;
    let contaminated = false;
    const completed: string[] = [];

    for (const step of rubric.order) {
      const ev = first.get(step);
      if (!ev) continue;
      let ok = true;
      if (step === "collect") {
        if (!glovesAt.get(ev.seq)) {
          contaminated = true;
          itemEarned -= rubric.penalties.no_gloves;
          issues.push("Collected without gloves: the item may be contaminated.");
        } else if (rubric.penalties.cross_contamination) {
          const prev = sharedGloves(ev);
          if (prev) {
            contaminated = true;
            itemEarned -= rubric.penalties.cross_contamination;
            issues.push(`Collected with the same gloves used for ${nameOf(prev)}. Change gloves between items so nothing transfers.`);
          }
        }
        if (rule && (ev.tool ?? "hand") !== rule.collect_tool) {
          ok = false;
          itemEarned -= rubric.penalties.wrong_tool;
          issues.push(`Collected with an unsuitable technique (${ev.tool ?? "hand"}).`);
        }
      }
      if (step === "package") {
        if (!first.has("collect")) {
          ok = false;
          issues.push("Packaging was recorded before the item was collected.");
        } else if (rule && !rule.package_tools.includes(ev.tool ?? "")) {
          ok = false;
          itemEarned -= rubric.penalties.wrong_package;
          issues.push(`Packaged in an unsuitable container (${ev.tool ?? "none"}).`);
        }
      }
      if (ok) {
        itemEarned += rubric.step_points[step] ?? 0;
        completed.push(step);
      }
    }

    // Order violations: any done step that happened before an earlier-ordered done step.
    for (let i = 0; i < rubric.order.length; i++) {
      for (let j = i + 1; j < rubric.order.length; j++) {
        const a = first.get(rubric.order[i]);
        const b = first.get(rubric.order[j]);
        if (a && b && b.seq < a.seq) {
          itemEarned -= rubric.penalties.out_of_order;
          issues.push(`${cap(LABELS[rubric.order[j]])} happened before ${LABELS[rubric.order[i]]}.`);
        }
      }
    }

    const left = leftNote.has(item.id) && !first.has("collect");
    if (left) issues.push("Left in place, but it is linked to the incident and should have been collected.");
    for (const step of rubric.order) {
      if (!first.has(step) && !(left && (step === "collect" || step === "package"))) issues.push(`Missing ${LABELS[step]}.`);
    }

    earned += itemEarned;
    evidenceFeedback.push({
      evidence_id: item.id,
      type: item.type,
      earned: Math.max(0, itemEarned),
      possible: perStepTotal,
      steps_completed: completed,
      issues,
      contaminated,
      left_in_place: left,
      note: left ? leftNote.get(item.id) ?? null : null,
    });
  }

  // Handoff: every packaged item handed to a named recipient, with its seal condition checked.
  const handoffPoints = rubric.global.handoff ?? 0;
  if (handoffPoints > 0) {
    max += handoffPoints;
    const packaged = new Map<string, SimEvent>();
    for (const e of sorted) if (e.action === "package" && e.evidence_id && !packaged.has(e.evidence_id)) packaged.set(e.evidence_id, e);
    const handoffs = new Map<string, SimEvent>();
    for (const e of sorted) if (e.action === "handoff" && e.evidence_id) handoffs.set(e.evidence_id, e);
    const typeOf = new Map(manifest.map((m) => [m.id, m.type]));
    let missing = 0;
    let unnamed = 0;
    let early = 0;
    let wrongSeal = 0;
    for (const [id, pack] of packaged) {
      const h = handoffs.get(id);
      if (!h) { missing++; continue; }
      if (h.seq < pack.seq) early++;
      if (!text(h.payload?.recipient)) unnamed++;
      const truth = sealCondition(rubric.evidence[typeOf.get(id) ?? ""], pack.tool);
      if (h.payload?.seal !== truth) wrongSeal++;
    }
    if (packaged.size === 0) {
      globalIssues.push("Nothing was packaged, so no evidence could be handed over.");
    } else {
      if (missing === 0 && unnamed === 0 && early === 0) earned += Math.ceil(handoffPoints / 2);
      if (missing === 0 && wrongSeal === 0) earned += Math.floor(handoffPoints / 2);
      if (missing > 0) globalIssues.push(`${missing} packaged item(s) were not handed over, so the chain of custody stops at the scene.`);
      if (unnamed > 0) globalIssues.push(`${unnamed} handover(s) did not name who received the evidence.`);
      if (early > 0) globalIssues.push(`${early} item(s) were handed over before they were sealed.`);
      if (wrongSeal > 0) globalIssues.push(`${wrongSeal} seal condition(s) were recorded wrongly. Check every seal before you hand an item over.`);
    }
  }

  const score = Math.max(0, earned);
  return {
    score,
    max_score: max,
    passed: max > 0 && score / max >= rubric.pass_ratio,
    global_issues: globalIssues,
    evidence: evidenceFeedback,
  };
}

export function validateEvents(events: unknown, manifest: ManifestItem[]): SimEvent[] {
  if (!Array.isArray(events)) throw new Error("events must be an array");
  if (events.length === 0 || events.length > 2000) throw new Error("events must contain 1-2000 items");
  const ids = new Set(manifest.map((m) => m.id));
  let lastSeq = 0;
  return events.map((raw) => {
    if (raw === null || typeof raw !== "object" || Array.isArray(raw)) throw new Error("invalid event");
    const e = raw as SimEvent;
    if (!Number.isInteger(e.seq) || e.seq <= lastSeq || e.seq > 2_147_483_647) {
      throw new Error("event seq must be strictly increasing 32-bit integers");
    }
    lastSeq = e.seq;
    if (typeof e.action !== "string" || !KNOWN_ACTIONS.has(e.action)) throw new Error(`unknown action ${e.action}`);
    if (e.evidence_id != null && !ids.has(e.evidence_id)) throw new Error(`unknown evidence ${e.evidence_id}`);
    if (ITEM_ACTIONS.has(e.action) && !e.evidence_id) throw new Error(`${e.action} requires evidence_id`);
    if (e.payload != null && (typeof e.payload !== "object" || Array.isArray(e.payload))) throw new Error("invalid event payload");
    if (e.payload != null && JSON.stringify(e.payload).length > 4000) throw new Error("event payload too large");
    if (e.tool != null && (typeof e.tool !== "string" || e.tool.length > 40)) throw new Error("invalid tool");
    if (e.client_ts != null && (
      typeof e.client_ts !== "string"
      || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,9})?(?:Z|[+-]\d{2}:\d{2})$/.test(e.client_ts)
      || !Number.isFinite(Date.parse(e.client_ts))
    )) throw new Error("invalid event timestamp");
    return {
      seq: e.seq,
      action: e.action,
      evidence_id: e.evidence_id ?? null,
      tool: e.tool ?? null,
      payload: e.payload ?? {},
      client_ts: e.client_ts == null ? null : new Date(e.client_ts).toISOString(),
    };
  });
}

// ---------------------------------------------------------------------------------------------
// Professor-generated cases (case_sessions): one rubric covers every evidence type, and the
// student's conclusion ("what happened, and which evidence shows it") is scored on top.

export const CASE_RUBRIC: Rubric = {
  global: { sign_log_before_evidence: 2, submit_report: 1, scene_photos: 2, handoff: 2 },
  evidence: {
    cartridge_case: { collect_tool: "hand", package_tools: ["paper_bag", "plastic_bag", "evidence_box"] },
    latent_print: { collect_tool: "print_kit", package_tools: ["paper_bag"] },
    bloodstain: { collect_tool: "swab_kit", package_tools: ["paper_bag"] },
    questioned_document: { collect_tool: "hand", package_tools: ["paper_bag", "plastic_bag"] },
    hair_fiber: { collect_tool: "forceps", package_tools: ["paper_bag"] },
    shoe_print: { collect_tool: "casting_kit", package_tools: ["paper_bag", "evidence_box"] },
    tool_mark: { collect_tool: "casting_kit", package_tools: ["evidence_box"] },
    broken_glass: { collect_tool: "forceps", package_tools: ["evidence_box"] },
    knife: { collect_tool: "hand", package_tools: ["evidence_box"] },
    firearm: { collect_tool: "hand", package_tools: ["evidence_box"] },
    bullet: { collect_tool: "forceps", package_tools: ["evidence_box", "paper_bag"] },
    blunt_weapon: { collect_tool: "hand", package_tools: ["paper_bag"] },
    drug_packet: { collect_tool: "hand", package_tools: ["plastic_bag"] },
    digital_scale: { collect_tool: "hand", package_tools: ["plastic_bag", "evidence_box"] },
    // Added 2026-11 (mirrors EvidenceType in the app).
    cigarette_butt: { collect_tool: "forceps", package_tools: ["paper_bag"] },
    drinking_glass: { collect_tool: "hand", package_tools: ["evidence_box"] },
    cell_phone: { collect_tool: "hand", package_tools: ["evidence_box", "plastic_bag"] },
    wallet: { collect_tool: "hand", package_tools: ["paper_bag"] },
    syringe: { collect_tool: "hand", package_tools: ["evidence_box"] },
    pill_bottle: { collect_tool: "hand", package_tools: ["plastic_bag"] },
    crowbar: { collect_tool: "hand", package_tools: ["paper_bag", "evidence_box"] },
    screwdriver: { collect_tool: "hand", package_tools: ["evidence_box"] },
    glove: { collect_tool: "hand", package_tools: ["paper_bag"] },
    ski_mask: { collect_tool: "hand", package_tools: ["paper_bag"] },
    rope: { collect_tool: "hand", package_tools: ["paper_bag"] },
    magazine: { collect_tool: "hand", package_tools: ["evidence_box"] },
    bloody_cloth: { collect_tool: "hand", package_tools: ["paper_bag"] },
    shoe: { collect_tool: "hand", package_tools: ["paper_bag", "evidence_box"] },
    jewelry_box: { collect_tool: "hand", package_tools: ["evidence_box"] },
    torn_fabric: { collect_tool: "forceps", package_tools: ["paper_bag"] },
    cash_bundle: { collect_tool: "hand", package_tools: ["paper_bag"] },
    spray_can: { collect_tool: "hand", package_tools: ["plastic_bag"] },
    hammer: { collect_tool: "hand", package_tools: ["paper_bag"] },
    brick: { collect_tool: "hand", package_tools: ["paper_bag", "evidence_box"] },
    // Second set, 2026-11 (mirrors EvidenceType in the app).
    duct_tape: { collect_tool: "hand", package_tools: ["paper_bag"] },
    zip_ties: { collect_tool: "hand", package_tools: ["paper_bag"] },
    bolt_cutters: { collect_tool: "hand", package_tools: ["paper_bag", "evidence_box"] },
    flashlight: { collect_tool: "hand", package_tools: ["evidence_box", "paper_bag"] },
    handbag: { collect_tool: "hand", package_tools: ["paper_bag"] },
    broken_bottle: { collect_tool: "hand", package_tools: ["evidence_box"] },
    brass_knuckles: { collect_tool: "hand", package_tools: ["paper_bag", "evidence_box"] },
    shotgun_shell: { collect_tool: "hand", package_tools: ["paper_bag", "evidence_box"] },
    ammo_box: { collect_tool: "hand", package_tools: ["evidence_box"] },
    burnt_spoon: { collect_tool: "hand", package_tools: ["evidence_box"] },
    glass_pipe: { collect_tool: "hand", package_tools: ["evidence_box"] },
    paint_marker: { collect_tool: "hand", package_tools: ["plastic_bag"] },
  },
  step_points: { marker: 1, photograph: 1, photograph_scale: 1, collect: 2, package: 2 },
  order: ["marker", "photograph", "photograph_scale", "collect", "package"],
  penalties: { no_gloves: 3, wrong_tool: 2, wrong_package: 2, out_of_order: 1, cross_contamination: 1 },
  pass_ratio: 0.7,
};

/** Everyday objects placed to mislead (mirrors EvidenceType.redHerring and private.red_herring_types()). */
export const RED_HERRINGS: string[] = [
  "coffee_mug", "tv_remote", "house_keys", "eyeglasses", "newspaper", "soda_can", "water_bottle", "receipt", "pen", "book",
  "umbrella", "toy_car", "hairbrush", "lipstick", "coins", "headphones", "tissue_box", "candle", "sock", "cap",
  "matchbox", "phone_charger", "playing_cards", "food_wrapper", "apple", "ashtray", "paper_cup", "scissors", "notebook", "watch",
  "stapler", "calculator", "lighter", "hand_sanitizer", "game_controller", "sticky_notes", "tape_measure", "flip_flop",
];
CASE_RUBRIC.red_herrings = RED_HERRINGS;

/** Points lost for each red herring cited as proof of what happened. */
const RED_HERRING_PENALTY = 1;

export const CASE_TYPES: Record<string, string> = {
  theft: "Theft", burglary: "Burglary", assault: "Assault", homicide: "Homicide",
  murder: "Murder", rape: "Rape", kidnapping: "Kidnapping", poisoning: "Poisoning",
  shooting: "Shooting", drug_possession: "Drug possession", robbery: "Robbery", vandalism: "Vandalism",
};

/** Evidence that actually points to each case type (the answer key for "which evidence shows it"). */
const INDICATIVE: Record<string, string[]> = {
  theft: ["latent_print", "questioned_document", "wallet", "jewelry_box", "handbag"],
  burglary: ["tool_mark", "broken_glass", "shoe_print", "crowbar", "screwdriver", "torn_fabric", "bolt_cutters"],
  assault: ["bloodstain", "blunt_weapon", "hair_fiber", "hammer", "bloody_cloth", "broken_bottle", "brass_knuckles"],
  homicide: ["bloodstain", "knife", "rope", "bloody_cloth", "duct_tape", "zip_ties"],
  murder: ["knife", "questioned_document", "bloodstain", "bloody_cloth", "rope"],
  rape: ["torn_fabric", "hair_fiber"],
  kidnapping: ["zip_ties", "duct_tape", "rope", "questioned_document"],
  poisoning: ["drinking_glass", "pill_bottle", "syringe"],
  shooting: ["cartridge_case", "bullet", "firearm", "magazine", "shotgun_shell", "ammo_box"],
  drug_possession: ["drug_packet", "digital_scale", "questioned_document", "syringe", "pill_bottle", "cash_bundle", "burnt_spoon", "glass_pipe"],
  robbery: ["firearm", "questioned_document", "ski_mask", "zip_ties"],
  vandalism: ["broken_glass", "blunt_weapon", "tool_mark", "spray_can", "brick", "paint_marker"],
};

const TYPE_POINTS = 4;
/** Partial credit for "Insufficient evidence" when nothing collected shows what happened. */
const INSUFFICIENT_POINTS = 2;
/** The conclusion's case_type when the student judges the evidence insufficient. */
export const INSUFFICIENT = "insufficient";
/** Shortest statement of what still needs confirmation that earns its point. */
const MIN_OPEN_QUESTION = 15;

export type Relation = "supports" | "contradicts" | "uncertain";

/** What each item really was, revealed only in feedback after grading. */
export type ItemRole = {
  evidence_id: string;
  type: string;
  /** key: shows what happened. relevant: linked to the incident but not proof of its type. distractor: unrelated. */
  role: "key" | "relevant" | "distractor";
  /** collected, left (documented and left in place), documented, or untouched. */
  handled: "collected" | "left" | "documented" | "untouched";
  /** How the student classified it in the report, if they did. */
  relation: Relation | null;
  explanation: string;
};

export type ConclusionResult = {
  chosen_type: string | null;
  correct_type: string;
  type_correct: boolean;
  insufficient: boolean;
  supporting_correct: number;
  supporting_wrong: number;
  supporting_possible: number;
  red_herrings_cited: number;
  /** Points for weighing evidence that doesn't fit (0-1). */
  alternatives_point: number;
  /** Points for saying what still needs confirmation (0-1). */
  confirmation_point: number;
  earned: number;
  possible: number;
  notes: string[];
  item_roles: ItemRole[];
};

/** Indicative of [caseType]: the answer key for "which evidence shows it". */
function indicativeOf(caseType: string | null): Set<string> {
  return new Set(caseType ? INDICATIVE[caseType] ?? [] : []);
}

function caseName(t: string | null): string {
  if (!t) return "";
  return (CASE_TYPES[t] ?? t).toLowerCase();
}

/**
 * Scores the last "conclude" event against the case's real type.
 *
 * payload: { case_type: one of CASE_TYPES or "insufficient",
 *            reasoning?: [{ evidence_id, relation: supports|contradicts|uncertain, note? }],
 *            evidence?: [ids] (older apps: every id counts as "supports"),
 *            open_questions?: what still needs confirmation (free text) }
 */
export function scoreConclusion(events: SimEvent[], manifest: ManifestItem[], caseType: string): ConclusionResult {
  const sorted = [...events].sort((a, b) => a.seq - b.seq);
  const last = sorted.filter((e) => e.action === "conclude").pop();
  const rawChosen = typeof last?.payload?.case_type === "string" ? String(last.payload.case_type) : null;
  const insufficient = rawChosen === INSUFFICIENT;
  const chosen = rawChosen;

  // Relations from the report. Older apps sent only a list of supporting ids.
  const relations = new Map<string, Relation>();
  const reasoning = Array.isArray(last?.payload?.reasoning) ? (last!.payload!.reasoning as unknown[]) : null;
  if (reasoning) {
    for (const raw of reasoning) {
      const r = raw as { evidence_id?: unknown; relation?: unknown };
      if (typeof r?.evidence_id !== "string") continue;
      if (r.relation === "supports" || r.relation === "contradicts" || r.relation === "uncertain") relations.set(r.evidence_id, r.relation);
    }
  } else if (Array.isArray(last?.payload?.evidence)) {
    for (const id of (last!.payload!.evidence as unknown[]).map(String)) relations.set(id, "supports");
  }
  const openQuestions = typeof last?.payload?.open_questions === "string" ? last.payload.open_questions.trim() : "";

  const key = indicativeOf(caseType);
  const herrings = new Set(RED_HERRINGS);
  const typeOf = new Map(manifest.map((m) => [m.id, m.type]));
  const supportive = manifest.filter((m) => key.has(m.type));
  const roleOf = (t: string): ItemRole["role"] => (key.has(t) ? "key" : herrings.has(t) ? "distractor" : "relevant");

  let right = 0;
  let wrong = 0;
  let herringsCited = 0;
  for (const [id, rel] of relations) {
    const t = typeOf.get(id);
    if (!t || rel !== "supports") continue;
    if (key.has(t)) right++;
    else if (herrings.has(t)) herringsCited++;
    else wrong++;
  }

  // What the student collected, left and documented.
  const collected = new Set(sorted.filter((e) => e.action === "collect" && e.evidence_id).map((e) => e.evidence_id!));
  const left = new Set(sorted.filter((e) => e.action === "leave_in_place" && e.evidence_id).map((e) => e.evidence_id!));
  const documented = new Set(sorted.filter((e) => ["marker", "photograph", "photograph_scale"].includes(e.action) && e.evidence_id).map((e) => e.evidence_id!));
  const collectedKey = [...collected].filter((id) => key.has(typeOf.get(id) ?? "")).length;

  // Type: right type full marks; "insufficient" earns partial credit only when nothing collected shows the type.
  const typeCorrect = chosen === caseType;
  let typePoints = typeCorrect ? TYPE_POINTS : 0;
  const notes: string[] = [];
  if (!chosen) notes.push("No conclusion was given about what happened.");
  else if (insufficient) {
    if (collectedKey === 0) {
      typePoints = INSUFFICIENT_POINTS;
      notes.push(`"Insufficient evidence" was a fair call for what you collected, but the scene held evidence of ${caseName(caseType)} that should have been collected.`);
    } else {
      notes.push(`You collected evidence that shows ${caseName(caseType)}, so the evidence was sufficient to conclude.`);
    }
  } else if (!typeCorrect) {
    notes.push(`The evidence points to ${caseName(caseType)}, not ${caseName(chosen)}.`);
  }

  // Weighing what doesn't fit: classify items that don't support your conclusion as contradicting
  // or uncertain. Earned automatically when everything you collected supports the right conclusion.
  const chosenKey = indicativeOf(insufficient ? null : chosen);
  const nonFitting = [...collected].filter((id) => !chosenKey.has(typeOf.get(id) ?? ""));
  const weighed = nonFitting.filter((id) => relations.get(id) === "contradicts" || relations.get(id) === "uncertain"
    || (left.has(id) && !collected.has(id)));
  const keyDismissed = [...relations].filter(([id, rel]) => rel === "contradicts" && chosenKey.has(typeOf.get(id) ?? "")).length;
  const alternativesPoint = chosen && keyDismissed === 0 && (nonFitting.length === 0 || weighed.length > 0) ? 1 : 0;
  if (chosen && nonFitting.length > 0 && weighed.length === 0) {
    notes.push("Some evidence you collected doesn't fit your conclusion. Mark whether it contradicts your conclusion or is inconclusive.");
  }
  if (keyDismissed > 0) notes.push("Evidence that supports your conclusion was marked as contradicting it.");

  // What still needs confirmation (lab results, comparisons, interviews).
  const uncertainCount = [...relations.values()].filter((r) => r === "uncertain").length;
  const confirmationPoint = chosen && (openQuestions.length >= MIN_OPEN_QUESTION || uncertainCount > 0) ? 1 : 0;
  if (chosen && !confirmationPoint) notes.push("Say what still needs confirmation, such as lab analysis or comparisons, before the conclusion is final.");

  if (right < supportive.length) notes.push(`${supportive.length - right} key item(s) that show what happened were not cited as support.`);
  if (wrong > 0) notes.push(`${wrong} item(s) cited as support don't show what happened on their own. Mark them inconclusive instead.`);
  if (herringsCited > 0) notes.push(`${herringsCited} item(s) cited as support were distractors with no connection to the case.`);

  const supportEarned = Math.max(0, right - wrong);
  const item_roles: ItemRole[] = manifest.map((m) => {
    const role = roleOf(m.type);
    const handled: ItemRole["handled"] = collected.has(m.id) ? "collected" : left.has(m.id) ? "left" : documented.has(m.id) ? "documented" : "untouched";
    const explanation = role === "key"
      ? `Key evidence: it shows this was ${caseName(caseType)}.` + (handled === "collected" ? "" : " It should have been collected.")
      : role === "relevant"
      ? "Relevant: linked to the incident and able to identify who was there or test your first theory, but not proof of what happened on its own."
        + (handled === "collected" ? "" : " It should have been collected.")
      : "Distractor: an everyday object with no link to the incident."
        + (handled === "collected" ? " Collecting it earned nothing extra." : " Noting where it was and leaving it in place was enough.");
    return { evidence_id: m.id, type: m.type, role, handled, relation: relations.get(m.id) ?? null, explanation };
  });

  return {
    chosen_type: chosen,
    correct_type: caseType,
    type_correct: typeCorrect,
    insufficient,
    supporting_correct: right,
    supporting_wrong: wrong,
    supporting_possible: supportive.length,
    red_herrings_cited: herringsCited,
    alternatives_point: alternativesPoint,
    confirmation_point: confirmationPoint,
    earned: Math.max(0, typePoints + supportEarned - herringsCited * RED_HERRING_PENALTY + alternativesPoint + confirmationPoint),
    possible: TYPE_POINTS + supportive.length + 2,
    notes,
    item_roles,
  };
}

function cap(s: string): string {
  return s.charAt(0).toUpperCase() + s.slice(1);
}
