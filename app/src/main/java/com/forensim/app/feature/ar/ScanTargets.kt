package com.forensim.app.feature.ar

/**
 * A picture "Scan evidence" recognises: its image in assets/scan (made by
 * art/scan/make_scan_targets.py, printed by [ScanSheet]) and the evidence file shown on it.
 * To add one: put a busy, irregular picture in assets/scan and add an entry here.
 */
data class ScanTarget(
    val key: String,
    /** Under assets/. */
    val asset: String,
    /** Printed width in metres (the scan card sheet prints every picture this wide). */
    val widthM: Float,
    val content: HoloCardContent,
)

object ScanTargets {
    /** Printed size of each picture on the scan card sheet: 9 cm wide (12 cm tall at 3:4). */
    const val PRINT_WIDTH_M = 0.09f

    val all: List<ScanTarget> = listOf(
        ScanTarget("fingerprint", "scan/fingerprint.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Fingerprint",
            kicker = "Scanned evidence · Impressions",
            description = "Friction ridge skin leaves a pattern that is unique to each finger, even between identical twins, and stays the same for life.",
            facts = listOf("Patterns" to "Loop, whorl, arch", "How common" to "Loops ~65%, whorls ~30%, arches ~5%"),
            bullets = listOf(
                "Ridge flow, cores and deltas classify the pattern",
                "Minutiae: ridge endings, bifurcations, dots and islands",
                "Compared by ACE-V: analysis, comparison, evaluation, verification",
            ),
            notes = listOf(
                "Collect" to "Photograph with a scale first. Powder and lift on smooth surfaces; chemicals (ninhydrin) on paper.",
                "Package" to "Lift card in a paper envelope, sealed, labelled and signed.",
            ),
        )),
        ScanTarget("blood_spatter", "scan/blood_spatter.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Impact spatter",
            kicker = "Scanned evidence · Bloodstain pattern",
            description = "Drops thrown outward when a blood source is struck. Their shapes show where they came from and at what angle they hit.",
            facts = listOf("Impact angle" to "sin⁻¹(width ÷ length)", "Method" to "Stringing / tangent"),
            bullets = listOf(
                "The tail points in the direction the drop travelled",
                "Long, thin stains hit at a low angle; round ones near 90°",
                "Drips running down: the surface was upright while wet",
            ),
            notes = listOf(
                "Collect" to "Photograph with a scale and a grid before sampling. Swab a few stains; let swabs air-dry.",
                "Package" to "Paper envelopes, never plastic: damp blood rots in plastic.",
            ),
        )),
        ScanTarget("shoe_print", "scan/shoe_print.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Footwear impression",
            kicker = "Scanned evidence · Impressions",
            description = "The sole pattern links a shoe to the scene; cuts, nicks and wear make one shoe different from every other of the same model.",
            facts = listOf("Class features" to "Pattern, size, brand", "Individual" to "Wear, cuts, stones"),
            bullets = listOf(
                "Zig-zag tread and heel blocks: compare with sole databases",
                "Worn-smooth areas show how the wearer walks",
                "Random cuts and nicks are individual characteristics",
            ),
            notes = listOf(
                "Collect" to "Photograph straight down with a scale, lit from a low angle. Gel-lift dust prints; cast prints in soil.",
                "Package" to "Lifts and casts in boxes so they don't bend or crack.",
            ),
        )),
        ScanTarget("ransom_note", "scan/ransom_note.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Questioned document",
            kicker = "Scanned evidence · Documents",
            description = "A ransom note made of letters cut from magazines, to hide the writer's handwriting. The paper, glue and cut edges can still be traced.",
            facts = listOf("Type" to "Cut-and-paste letters", "Examined by" to "Document examiner"),
            bullets = listOf(
                "Typefaces and paper can be matched to the source magazines",
                "Glue, tape and folds can hold prints, hair and DNA",
                "The handwritten mark can be compared with suspects' samples",
            ),
            notes = listOf(
                "Collect" to "Wear gloves; hold it by the edges. Never fold, write on or staple it.",
                "Package" to "Flat in a paper envelope or clear sleeve, sealed and labelled.",
            ),
        )),
        ScanTarget("cartridge_headstamp", "scan/cartridge_headstamp.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Cartridge case headstamp",
            kicker = "Scanned evidence · Ballistics",
            description = "The base of a fired cartridge case. The stamp gives the calibre and maker; the marks pressed into it by the gun can identify that one firearm.",
            facts = listOf("Calibre" to "9 mm Luger", "Marks" to "Firing pin, extractor, ejector"),
            bullets = listOf(
                "Firing pin impression on the primer, here with a drag mark",
                "Extractor and ejector marks on the rim and base",
                "Compared under a comparison microscope or in IBIS",
            ),
            notes = listOf(
                "Collect" to "Pick up by the edges with gloved fingers or rubber-tipped forceps, never a pen inside it.",
                "Package" to "Small box or paper fold, one case per container.",
            ),
        )),
        // Syllabus subjects 1 to 6, two cards each (facts from the subject reviewers).
        ScanTarget("photo_scale", "scan/photo_scale.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Close-up with scale",
            kicker = "Subject 1 · Forensic photography",
            description = "Evidence is photographed where it lies, from overall to mid-range to close-up. Close-ups are taken first without a scale, then with one.",
            facts = listOf("Order" to "Overall > mid-range > close-up", "Camera" to "Perpendicular to the surface"),
            bulletsCaption = "What this photo shows",
            bullets = listOf(
                "An L-shaped scale gives size in two directions",
                "The evidence marker number matches the photo log",
                "Nothing moved, touched or collected before the photo",
            ),
            notes = listOf(
                "Log" to "Record every shot: number, time, description and camera position.",
                "Court" to "Never delete images, even poor ones; keep the original files and the chain of custody.",
            ),
        )),
        ScanTarget("lens_fstops", "scan/lens_fstops.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Camera lens and aperture",
            kicker = "Subject 1 · Forensic photography",
            description = "The aperture (diaphragm) is the adjustable opening that controls how much light enters. It is written as an f-number: a smaller number means a larger opening.",
            facts = listOf("Normal lens" to "~50 mm, like the human eye", "Exposure" to "Aperture, shutter, ISO"),
            bulletsCaption = "Key points",
            bullets = listOf(
                "f/2: wide open, more light, shallow depth of field",
                "f/16: small opening, less light, deep depth of field",
                "Wide-angle for small rooms; macro lens for life-size close-ups",
            ),
            notes = listOf(
                "Aberrations" to "Spherical, chromatic, astigmatism, coma, curvature of field and distortion.",
                "At the scene" to "Manual-control camera, normal, wide and macro lenses, flash, tripod and scales.",
            ),
        )),
        ScanTarget("fingerprint_patterns", "scan/fingerprint_patterns.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Fingerprint patterns",
            kicker = "Subject 2 · Personal identification",
            description = "Every fingerprint belongs to one of three basic patterns: loop, whorl or arch. Identification itself rests on the minutiae of each ridge.",
            facts = listOf("Loop" to "~60–65%, 1 delta", "Whorl" to "~30–35%, 2+ deltas", "Arch" to "~5%, no delta"),
            bulletsCaption = "Telling them apart",
            bullets = listOf(
                "Loop: ridges enter and leave on the same side (ulnar or radial)",
                "Whorl: circular ridges; plain, central pocket, double loop, accidental",
                "Arch: ridges flow across with a rise; plain or tented",
            ),
            notes = listOf(
                "Minutiae" to "Ridge ending, bifurcation, dot or island, short ridge, enclosure, spur, bridge.",
                "History" to "Galton (1892) showed prints are individual and permanent; Henry built the classification system.",
            ),
        )),
        ScanTarget("dna_profile", "scan/dna_profile.png", PRINT_WIDTH_M, HoloCardContent(
            title = "DNA profile (STR)",
            kicker = "Subject 2 · Personal identification",
            description = "DNA is amplified by PCR and its short tandem repeats (STRs) are typed. Each peak is an allele; except for identical twins, every person's profile is unique.",
            facts = listOf("Method" to "PCR + STR typing", "Pioneer" to "Sir Alec Jeffreys, 1984"),
            bulletsCaption = "Reading the chart",
            bullets = listOf(
                "Each box is a locus; one or two peaks for the two inherited alleles",
                "AMEL shows sex: X only is female, X and Y is male",
                "Sources: blood, saliva, semen, hair roots, touch DNA, bone, teeth",
            ),
            notes = listOf(
                "Collect" to "Gloves and mask, change gloves between items, air-dry stains, package in paper, keep cool.",
                "Limits" to "Contamination, degradation, mixtures, twins; DNA shows contact, not guilt. Rule on DNA Evidence (A.M. No. 06-11-5-SC).",
            ),
        )),
        ScanTarget("tlc_plate", "scan/tlc_plate.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Thin-layer chromatography",
            kicker = "Subject 3 · Chemistry & toxicology",
            description = "TLC separates the components of a mixture. Spots from a questioned sample are compared with known standards run on the same plate.",
            facts = listOf("Rf" to "spot distance ÷ solvent front", "Type" to "Presumptive (screening)"),
            bulletsCaption = "On this plate",
            bullets = listOf(
                "Q1 has a spot at Rf 0.42, like Standard A, plus an unknown",
                "Q2 matches Standard B at Rf 0.71",
                "Same Rf suggests, but does not prove, the same substance",
            ),
            notes = listOf(
                "Confirm" to "GC-MS (the gold standard) or FTIR; only confirmed results are reported as the identity.",
                "Colour tests" to "Marquis (opiates, amphetamines), Scott (cocaine), Simon's (meth), Duquenois-Levine (marijuana).",
            ),
        )),
        ScanTarget("poison_label", "scan/poison_label.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Poison: sodium cyanide",
            kicker = "Subject 3 · Chemistry & toxicology",
            description = "A poison is any substance that in sufficient quantity causes illness, injury or death. Cyanide is an asphyxiant: it blocks cellular respiration.",
            facts = listOf("Class" to "Asphyxiant", "Sign" to "Bitter almond odour"),
            bulletsCaption = "Key points",
            bullets = listOf(
                "\"Only the dose makes a thing not a poison\": Paracelsus",
                "LD50: the dose that kills half a test population; lower is more toxic",
                "Corrosives, irritants, neurotics and asphyxiants (CO, cyanide)",
            ),
            notes = listOf(
                "Handle" to "Never sniff or taste. Seal the container as found and label it as hazardous evidence.",
                "Pioneer" to "Mathieu Orfila (1814), the father of toxicology; Marsh test for arsenic (1836).",
            ),
        )),
        ScanTarget("signature_comparison", "scan/signature_comparison.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Signature comparison",
            kicker = "Subject 4 · Questioned documents",
            description = "A questioned signature (Q) is compared with known genuine signatures (K). A copied signature often has the right shape but the wrong line quality.",
            facts = listOf("Known" to "K1, K2", "Questioned" to "Q1"),
            bulletsCaption = "Signs of forgery",
            bullets = listOf(
                "Tremor and slow, drawn strokes",
                "Blunt beginnings and endings, unusual pen lifts",
                "Patching, retouching, heavy uniform pressure, guide lines",
            ),
            notes = listOf(
                "Types" to "Simple (spurious), simulated (copied freehand) and traced forgery.",
                "Tools" to "Hand lens, stereomicroscope, oblique and transmitted light, VSC.",
            ),
        )),
        ScanTarget("altered_check", "scan/altered_check.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Altered check",
            kicker = "Subject 4 · Questioned documents",
            description = "The amount on this check was raised: a 1 was overwritten to make 7, and \"Seven\" was added in another hand and ink.",
            facts = listOf("Alteration" to "Addition / overwriting", "Original" to "P1,500.00"),
            bulletsCaption = "What to look for",
            bullets = listOf(
                "Heavier, darker strokes over the original figure",
                "Different ink and writing in the amount in words",
                "Disturbed paper fibres where anything was erased",
            ),
            notes = listOf(
                "Detect" to "Magnification, oblique and transmitted light, UV and infrared (inks that look alike glow differently).",
                "Prove" to "That a change was made, what was first written, and when or by whom if the evidence allows.",
            ),
        )),
        ScanTarget("polygraph_chart", "scan/polygraph_chart.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Polygraph chart",
            kicker = "Subject 5 · Polygraph",
            description = "The chart records breathing, skin conductance (EDA) and cardio while questions are asked. Reactions to relevant (R) questions are compared with comparison (C) questions.",
            facts = listOf("Questions" to "3–5 charts, 20–30 s apart", "Scale" to "−3 to +3 per question"),
            bulletsCaption = "On this chart",
            bullets = listOf(
                "At R4 and R6: breathing slows, EDA rises, cardio climbs",
                "Coughs and movement are marked as artefacts",
                "Total −7: Deception Indicated (DI)",
            ),
            notes = listOf(
                "Results" to "No Deception Indicated (NDI), Deception Indicated (DI) or Inconclusive.",
                "Scoring" to "Global evaluation, numerical scoring, or computer algorithms.",
            ),
        )),
        ScanTarget("polygraph_instrument", "scan/polygraph_instrument.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Polygraph sensors",
            kicker = "Subject 5 · Polygraph",
            description = "The polygraph records body changes linked to stress, not lies themselves. Four kinds of sensor are attached to the examinee.",
            facts = listOf("Records" to "Breathing, BP, skin, movement", "Answers" to "Yes or no only"),
            bulletsCaption = "The components",
            bullets = listOf(
                "Pneumograph: tubes round the chest and abdomen (breathing)",
                "Cardiosphygmograph: arm cuff (blood pressure and pulse)",
                "Galvanograph (EDA): finger electrodes; motion sensor in the seat",
            ),
            notes = listOf(
                "Phases" to "Pre-test interview, in-test (chart collection), post-test.",
                "Room" to "Quiet, private and comfortable; the examinee rested and fit.",
            ),
        )),
        ScanTarget("bullet_striations", "scan/bullet_striations.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Bullet comparison",
            kicker = "Subject 6 · Forensic ballistics",
            description = "Under a comparison microscope, a questioned bullet (Q) and a test-fired bullet (K) are viewed side by side. When the striations line up, both came from the same barrel.",
            facts = listOf("Instrument" to "Comparison microscope", "Pioneer" to "Gravelle, 1925; Goddard"),
            bulletsCaption = "What the marks are",
            bullets = listOf(
                "Broad bands: land and groove impressions (class characteristics)",
                "Fine striations: random tool and wear marks (individual)",
                "No two barrels leave the same striations, even made one after another",
            ),
            notes = listOf(
                "Test fire" to "Into a bullet recovery box (cotton waste) or a water tank.",
                "Mark" to "Bullets on the base or nose, never on the striated bearing surface.",
            ),
        )),
        ScanTarget("cartridge_anatomy", "scan/cartridge_anatomy.png", PRINT_WIDTH_M, HoloCardContent(
            title = "Parts of a cartridge",
            kicker = "Subject 6 · Forensic ballistics",
            description = "A cartridge (a round) is one complete unit of ammunition. The firing pin strikes the primer, which ignites the gunpowder, whose gas pushes the bullet out.",
            facts = listOf("Parts" to "Bullet, case, powder, primer", "Priming" to "Center-fire"),
            bulletsCaption = "The four parts",
            bullets = listOf(
                "Bullet: the projectile that leaves the barrel",
                "Cartridge case: usually brass, holds everything together",
                "Gunpowder (propellant) and the impact-sensitive primer",
            ),
            notes = listOf(
                "Priming" to "Pin-fire (obsolete), rim-fire (.22) and center-fire (Boxer: 1 flash hole; Berdan: 2+).",
                "Branches" to "Interior, exterior and terminal ballistics.",
            ),
        )),
    )

    fun byKey(key: String): ScanTarget? = all.firstOrNull { it.key == key }
}
