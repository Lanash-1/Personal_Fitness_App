#!/usr/bin/env python3
"""Builds app/src/main/assets/seed/exercises.json from the public-domain free-exercise-db.

Usage:
    python3 tools/build_exercise_seed.py /path/to/free-exercise-db/dist/exercises.json

Source: https://github.com/yuhonas/free-exercise-db (exercise text released under The Unlicense).
Only the text is used. The upstream images are NOT public domain and are not bundled.

What this adds on top of the upstream data:
  * a movement pattern for strength exercises, which is what training plans are built from;
  * the equipment each exercise needs, in the app's own terms;
  * a curated shortlist ("staples") with a preference rank per pattern, so generated plans use
    well-known exercises instead of whatever happens to match;
  * a few common home exercises the upstream list lacks.

Bump SEED_VERSION whenever the output changes: the app re-imports when the number goes up.
"""
import json
import re
import sys
from pathlib import Path

SEED_VERSION = 1
OUT = Path(__file__).resolve().parent.parent / "app/src/main/assets/seed/exercises.json"

B, I, A = "BEGINNER", "INTERMEDIATE", "ADVANCED"

# id -> (pattern, gear, rank, level, display name or None). Rank orders the choices within a
# pattern: the plan generator takes the lowest rank the user's equipment and level allow.
STAPLES = {
    # Squat
    "Barbell_Squat": ("SQUAT", ["BARBELL"], 1, B, None),
    "Leg_Press": ("SQUAT", ["MACHINE"], 2, B, None),
    "Dumbbell_Squat": ("SQUAT", ["DUMBBELLS"], 3, B, None),
    "Goblet_Squat": ("SQUAT", ["KETTLEBELL"], 4, B, None),
    "Plie_Dumbbell_Squat": ("SQUAT", ["DUMBBELLS"], 5, B, "Dumbbell Sumo Squat"),
    "Squats_-_With_Bands": ("SQUAT", ["BANDS"], 6, B, "Band Squat"),
    "Bodyweight_Squat": ("SQUAT", [], 7, B, None),
    "Front_Barbell_Squat": ("SQUAT", ["BARBELL"], 8, A, "Front Squat"),
    # Hinge
    "Romanian_Deadlift": ("HINGE", ["BARBELL"], 1, B, None),
    "Barbell_Deadlift": ("HINGE", ["BARBELL"], 2, I, "Deadlift"),
    "Stiff-Legged_Dumbbell_Deadlift": ("HINGE", ["DUMBBELLS"], 3, B, "Dumbbell Romanian Deadlift"),
    "One-Arm_Kettlebell_Swings": ("HINGE", ["KETTLEBELL"], 4, B, "Kettlebell Swing"),
    "Band_Good_Morning": ("HINGE", ["BANDS"], 5, B, None),
    "Hyperextensions_Back_Extensions": ("HINGE", ["MACHINE"], 6, B, "Back Extension"),
    # Lunge
    "Dumbbell_Lunges": ("LUNGE", ["DUMBBELLS"], 1, B, "Dumbbell Lunge"),
    "Split_Squat_with_Dumbbells": ("LUNGE", ["DUMBBELLS"], 2, B, "Dumbbell Split Squat"),
    "Barbell_Lunge": ("LUNGE", ["BARBELL"], 3, I, None),
    "Bodyweight_Walking_Lunge": ("LUNGE", [], 6, B, "Walking Lunge"),
    "Step-up_with_Knee_Raise": ("LUNGE", [], 7, B, "Step-Up"),
    # Horizontal push
    "Barbell_Bench_Press_-_Medium_Grip": ("PUSH_HORIZONTAL", ["BARBELL", "BENCH"], 1, B, "Barbell Bench Press"),
    "Dumbbell_Bench_Press": ("PUSH_HORIZONTAL", ["DUMBBELLS", "BENCH"], 2, B, None),
    "Incline_Dumbbell_Press": ("PUSH_HORIZONTAL", ["DUMBBELLS", "BENCH"], 3, B, None),
    "Machine_Bench_Press": ("PUSH_HORIZONTAL", ["MACHINE"], 4, B, "Machine Chest Press"),
    "Dumbbell_Floor_Press": ("PUSH_HORIZONTAL", ["DUMBBELLS"], 5, B, None),
    "Pushups": ("PUSH_HORIZONTAL", [], 6, B, "Push-Up"),
    "Incline_Push-Up": ("PUSH_HORIZONTAL", [], 7, B, None),
    "Decline_Push-Up": ("PUSH_HORIZONTAL", [], 8, I, None),
    # Vertical push
    "Standing_Military_Press": ("PUSH_VERTICAL", ["BARBELL"], 1, B, "Overhead Press"),
    "Dumbbell_Shoulder_Press": ("PUSH_VERTICAL", ["DUMBBELLS"], 2, B, None),
    "Machine_Shoulder_Military_Press": ("PUSH_VERTICAL", ["MACHINE"], 3, B, "Machine Shoulder Press"),
    "Two-Arm_Kettlebell_Military_Press": ("PUSH_VERTICAL", ["KETTLEBELL"], 4, B, "Kettlebell Press"),
    "Shoulder_Press_-_With_Bands": ("PUSH_VERTICAL", ["BANDS"], 5, B, "Band Shoulder Press"),
    # Horizontal pull
    "Seated_Cable_Rows": ("PULL_HORIZONTAL", ["CABLE"], 1, B, "Seated Cable Row"),
    "Bent_Over_Barbell_Row": ("PULL_HORIZONTAL", ["BARBELL"], 2, I, "Barbell Row"),
    "One-Arm_Dumbbell_Row": ("PULL_HORIZONTAL", ["DUMBBELLS"], 3, B, None),
    "Bent_Over_Two-Dumbbell_Row": ("PULL_HORIZONTAL", ["DUMBBELLS"], 4, B, "Bent-Over Dumbbell Row"),
    "One-Arm_Kettlebell_Row": ("PULL_HORIZONTAL", ["KETTLEBELL"], 5, B, None),
    "Superman": ("PULL_HORIZONTAL", [], 9, B, None),
    # Vertical pull
    "Wide-Grip_Lat_Pulldown": ("PULL_VERTICAL", ["CABLE"], 1, B, "Lat Pulldown"),
    "Pullups": ("PULL_VERTICAL", ["PULL_UP_BAR"], 2, I, "Pull-Up"),
    "Chin-Up": ("PULL_VERTICAL", ["PULL_UP_BAR"], 3, I, None),
    "Band_Assisted_Pull-Up": ("PULL_VERTICAL", ["PULL_UP_BAR", "BANDS"], 4, B, None),
    "Bent-Arm_Dumbbell_Pullover": ("PULL_VERTICAL", ["DUMBBELLS", "BENCH"], 7, I, "Dumbbell Pullover"),
    # Core
    "Plank": ("CORE", [], 1, B, None),
    "Dead_Bug": ("CORE", [], 2, B, None),
    "Crunches": ("CORE", [], 3, B, "Crunch"),
    "Side_Bridge": ("CORE", [], 4, B, "Side Plank"),
    "Flat_Bench_Lying_Leg_Raise": ("CORE", [], 5, B, "Lying Leg Raise"),
    "Air_Bike": ("CORE", [], 7, B, "Bicycle Crunch"),
    "Mountain_Climbers": ("CORE", [], 8, B, "Mountain Climber"),
    "Russian_Twist": ("CORE", [], 9, I, None),
    "Cable_Crunch": ("CORE", ["CABLE"], 10, B, None),
    "Hanging_Leg_Raise": ("CORE", ["PULL_UP_BAR"], 11, A, None),
    # Glutes
    "Barbell_Hip_Thrust": ("GLUTE", ["BARBELL", "BENCH"], 1, I, None),
    "Barbell_Glute_Bridge": ("GLUTE", ["BARBELL"], 2, I, None),
    "Butt_Lift_Bridge": ("GLUTE", [], 3, B, "Glute Bridge"),
    "Single_Leg_Glute_Bridge": ("GLUTE", [], 4, B, "Single-Leg Glute Bridge"),
    "Glute_Kickback": ("GLUTE", [], 5, B, None),
    "Pull_Through": ("GLUTE", ["CABLE"], 6, B, "Cable Pull-Through"),
    # Arms
    "Barbell_Curl": ("BICEPS", ["BARBELL"], 1, B, None),
    "Dumbbell_Bicep_Curl": ("BICEPS", ["DUMBBELLS"], 2, B, "Dumbbell Curl"),
    "Hammer_Curls": ("BICEPS", ["DUMBBELLS"], 3, B, "Hammer Curl"),
    "Machine_Bicep_Curl": ("BICEPS", ["MACHINE"], 5, B, "Machine Curl"),
    "Triceps_Pushdown": ("TRICEPS", ["CABLE"], 1, B, None),
    "EZ-Bar_Skullcrusher": ("TRICEPS", ["BARBELL", "BENCH"], 2, I, "Skull Crusher"),
    "Lying_Dumbbell_Tricep_Extension": ("TRICEPS", ["DUMBBELLS", "BENCH"], 3, I, "Lying Dumbbell Triceps Extension"),
    "Dumbbell_One-Arm_Triceps_Extension": ("TRICEPS", ["DUMBBELLS"], 4, B, "Overhead Dumbbell Triceps Extension"),
    "Tricep_Dumbbell_Kickback": ("TRICEPS", ["DUMBBELLS"], 5, B, "Dumbbell Triceps Kickback"),
    "Speed_Band_Overhead_Triceps": ("TRICEPS", ["BANDS"], 6, B, "Band Overhead Triceps Extension"),
    "Bench_Dips": ("TRICEPS", [], 7, B, "Bench Dip"),
    "Push-Ups_-_Close_Triceps_Position": ("TRICEPS", [], 8, I, "Close-Grip Push-Up"),
    # Shoulders
    "Side_Lateral_Raise": ("SHOULDER_SIDE", ["DUMBBELLS"], 1, B, "Lateral Raise"),
    "Cable_Seated_Lateral_Raise": ("SHOULDER_SIDE", ["CABLE"], 2, B, "Cable Lateral Raise"),
    "Lateral_Raise_-_With_Bands": ("SHOULDER_SIDE", ["BANDS"], 3, B, "Band Lateral Raise"),
    "Face_Pull": ("REAR_DELT", ["CABLE"], 1, B, None),
    "Reverse_Flyes": ("REAR_DELT", ["DUMBBELLS"], 2, B, "Reverse Fly"),
    "Reverse_Machine_Flyes": ("REAR_DELT", ["MACHINE"], 3, B, "Reverse Machine Fly"),
    "Band_Pull_Apart": ("REAR_DELT", ["BANDS"], 4, B, None),
    # Lower leg and isolation
    "Standing_Calf_Raises": ("CALF", ["MACHINE"], 1, B, "Standing Calf Raise"),
    "Seated_Calf_Raise": ("CALF", ["MACHINE"], 2, B, None),
    "Standing_Dumbbell_Calf_Raise": ("CALF", ["DUMBBELLS"], 3, B, "Dumbbell Calf Raise"),
    "Calf_Raises_-_With_Bands": ("CALF", ["BANDS"], 4, B, "Band Calf Raise"),
    "Lying_Leg_Curls": ("LEG_CURL", ["MACHINE"], 1, B, "Lying Leg Curl"),
    "Seated_Leg_Curl": ("LEG_CURL", ["MACHINE"], 2, B, None),
    "Leg_Extensions": ("LEG_EXTENSION", ["MACHINE"], 1, B, "Leg Extension"),
}

# Other names people use, as comma-separated phrases, so search and the coach find the exercise
# whatever it is called. A phrase that is the whole of what was typed counts for a lot: "squat"
# on its own means the barbell squat, "curl" the dumbbell curl.
ALIASES = {
    "Pushups": "pushup, press-up, press up",
    "Pullups": "pullup, pull up",
    "Chin-Up": "chinup, chin up",
    "Standing_Military_Press": "ohp, military press, shoulder press, barbell shoulder press, barbell overhead press",
    "Romanian_Deadlift": "rdl, barbell romanian deadlift",
    "Barbell_Deadlift": "conventional deadlift, barbell deadlift",
    "Barbell_Bench_Press_-_Medium_Grip": "bench press, bench, flat bench, chest press",
    "Barbell_Squat": "squat, back squat",
    "Wide-Grip_Lat_Pulldown": "pulldown, lat pull down, wide grip lat pulldown",
    "Seated_Cable_Rows": "cable row, seated row",
    "Bent_Over_Barbell_Row": "row, bent over row, barbell bent over row",
    "Crunches": "abs, ab crunch",
    "Plank": "front plank",
    "Side_Bridge": "side bridge",
    "Butt_Lift_Bridge": "bridge, hip bridge, hip raise",
    "Bodyweight_Squat": "air squat, body weight squat",
    "Dumbbell_Bicep_Curl": "curl, bicep curl, biceps curl, db curl",
    "Barbell_Curl": "barbell bicep curl",
    "Side_Lateral_Raise": "side raise, dumbbell lateral raise, lateral",
    "Dumbbell_Shoulder_Press": "db shoulder press, dumbbell overhead press, db press",
    "Dumbbell_Bench_Press": "db bench press, db bench, dumbbell chest press",
    "Incline_Dumbbell_Press": "incline press, incline db press, incline dumbbell bench press",
    "Triceps_Pushdown": "tricep pushdown, pressdown, cable pushdown",
    "Leg_Press": "legpress",
    "Stiff-Legged_Dumbbell_Deadlift": "db rdl, dumbbell rdl, stiff leg deadlift",
    "One-Arm_Kettlebell_Swings": "swing, kb swing",
    "Dumbbell_Lunges": "db lunge",
    "Bodyweight_Walking_Lunge": "lunge, bodyweight lunge",
    "Standing_Calf_Raises": "calf raise",
    "Lying_Leg_Curls": "leg curl, hamstring curl",
    "Leg_Extensions": "quad extension",
    "Air_Bike": "bicycle, air bike",
    "Dead_Bug": "deadbug",
    "Dips_-_Triceps_Version": "dip, tricep dip",
    "Jumping_Jacks": "star jump",
    "Rope_Jumping": "skipping, jump rope, skipping rope",
    "Running_Treadmill": "run, running",
    "Jogging_Treadmill": "jog, jogging",
    "Walking_Treadmill": "walk, walking",
    "Bicycling": "cycling, cycle, bike ride",
    "Bicycling_Stationary": "exercise bike, spin bike, stationary bike",
}

# Upstream entries that have no instructions at all. These are written for this app.
HOW = {
    "One-Arm_Kettlebell_Swings": [
        "Stand with your feet a little wider than your shoulders and the kettlebell on the floor about a foot in front of you.",
        "Push your hips back with a flat back, take the handle in both hands and hike the kettlebell back between your legs.",
        "Drive your hips forward hard so the kettlebell floats up to chest height. Your arms only guide it; the power comes from your hips.",
        "Let it fall, hinge again as it passes your thighs, and go straight into the next repetition.",
    ],
    "Side_Bridge": [
        "Lie on your side with your elbow under your shoulder and your legs straight, one foot on top of the other.",
        "Lift your hips until your body is a straight line from head to feet.",
        "Hold, keeping your hips high and your chest facing forward.",
        "Lower with control, then repeat on the other side. One hold on each side counts as one set.",
    ],
    "Push_Press": [
        "Hold a barbell on the front of your shoulders with your hands just outside shoulder width and your feet hip-width apart.",
        "Dip a few inches by bending your knees, keeping your chest up.",
        "Drive up with your legs and use that momentum to press the bar overhead until your arms are straight.",
        "Lower the bar to your shoulders with control and reset before the next repetition.",
    ],
    "Side_Jackknife": [
        "Lie on your side with your legs straight, the lower arm on the floor in front of you and the upper hand behind your head.",
        "Raise your top leg and bring your upper elbow towards it, lifting your torso off the floor with your side muscles.",
        "Pause briefly at the top, then lower with control.",
        "Finish all repetitions on one side before switching.",
    ],
}

# Left out: no instructions upstream and not well enough defined to describe responsibly.
EXCLUDED = {"Iron_Cross"}

# Exercises held for time rather than counted in repetitions.
TIMED = {"Plank", "Side_Bridge", "custom_wall_sit"}

# Common home exercises the upstream list does not have. Instructions written for this app.
CUSTOM = [
    ("custom_reverse_lunge", "Reverse Lunge", "LUNGE", [], 5, B, ["quadriceps"], ["glutes", "hamstrings"], [
        "Stand tall with your feet hip-width apart.",
        "Step one foot straight back and lower until both knees are bent to about 90 degrees, front knee over the ankle.",
        "Push through the front heel to return to standing.",
        "Finish all repetitions on one side, then switch, or alternate legs."]),
    ("custom_bodyweight_good_morning", "Bodyweight Good Morning", "HINGE", [], 7, B, ["hamstrings"], ["glutes", "lower back"], [
        "Stand with feet hip-width apart, hands lightly behind your head, knees slightly bent.",
        "Push your hips back and lower your chest towards the floor, keeping your back flat.",
        "Stop when you feel a stretch in the back of your thighs.",
        "Squeeze your glutes to stand back up."]),
    ("custom_single_leg_rdl", "Single-Leg Romanian Deadlift", "HINGE", [], 8, B, ["hamstrings"], ["glutes", "lower back"], [
        "Stand on one leg with a slight bend in the knee. Hold a wall or chair lightly if you need balance.",
        "Hinge at the hip, reaching the free leg straight back as your chest lowers. Keep your back flat and hips level.",
        "Lower until your body is close to parallel with the floor or your hamstring is stretched.",
        "Drive the standing hip forward to return upright. Finish one side before switching."]),
    ("custom_pike_push_up", "Pike Push-Up", "PUSH_VERTICAL", [], 6, B, ["shoulders"], ["triceps"], [
        "Start in a push-up position, then walk your feet in and lift your hips so your body forms an upside-down V.",
        "Bend your elbows and lower the top of your head towards the floor between your hands.",
        "Press back up until your arms are straight.",
        "To make it harder, put your feet on a chair or step."]),
    ("custom_band_seated_row", "Band Seated Row", "PULL_HORIZONTAL", ["BANDS"], 6, B, ["middle back"], ["biceps", "lats"], [
        "Sit on the floor with legs extended and loop the band around your feet, holding an end in each hand.",
        "Sit tall with your arms straight and shoulders down.",
        "Pull your hands to your lower ribs, driving your elbows back and squeezing your shoulder blades together.",
        "Return slowly until your arms are straight."]),
    ("custom_band_lat_pulldown", "Band Lat Pulldown", "PULL_VERTICAL", ["BANDS"], 5, B, ["lats"], ["biceps", "middle back"], [
        "Anchor the band overhead, for example over the top of a closed door with a door anchor.",
        "Kneel or sit facing the anchor and hold the band with your arms reaching up, hands a little wider than your shoulders.",
        "Pull your elbows down and back until your hands reach your upper chest.",
        "Return slowly until your arms are straight overhead."]),
    ("custom_negative_pull_up", "Negative Pull-Up", "PULL_VERTICAL", ["PULL_UP_BAR"], 6, B, ["lats"], ["biceps", "middle back"], [
        "Stand on a box or chair so you can start with your chin above the bar, hands just outside shoulder width.",
        "Take your feet off the support and hold the top position for a moment.",
        "Lower yourself as slowly as you can, aiming for three to five seconds, until your arms are straight.",
        "Step back up and repeat. This builds the strength for full pull-ups."]),
    ("custom_reverse_snow_angel", "Reverse Snow Angel", "PULL_VERTICAL", [], 9, B, ["middle back"], ["shoulders", "lower back"], [
        "Lie face down with your arms by your sides, palms down, forehead just off the floor.",
        "Lift your arms and chest slightly, then sweep your arms out and overhead in a wide arc, keeping them off the floor.",
        "Sweep them back to your sides along the same arc.",
        "Move slowly and keep your neck relaxed."]),
    ("custom_band_curl", "Band Curl", "BICEPS", ["BANDS"], 4, B, ["biceps"], ["forearms"], [
        "Stand on the middle of the band with feet hip-width apart and hold an end in each hand, palms forward.",
        "Keeping your elbows by your sides, curl your hands towards your shoulders.",
        "Lower slowly until your arms are straight."]),
    ("custom_bodyweight_calf_raise", "Bodyweight Calf Raise", "CALF", [], 5, B, ["calves"], [], [
        "Stand with the balls of your feet on a step, heels hanging off. Hold a wall for balance.",
        "Rise onto your toes as high as you can and pause.",
        "Lower your heels below the step until you feel a stretch.",
        "To make it harder, do one leg at a time."]),
    ("custom_bird_dog", "Bird Dog", "CORE", [], 6, B, ["abdominals"], ["lower back", "glutes"], [
        "Start on your hands and knees, hands under shoulders and knees under hips.",
        "Reach one arm forward and the opposite leg back until both are level with your body.",
        "Hold for a moment without letting your hips tilt, then return.",
        "Alternate sides."]),
    ("custom_wall_sit", "Wall Sit", "SQUAT", [], 9, B, ["quadriceps"], ["glutes"], [
        "Stand with your back against a wall and walk your feet forward.",
        "Slide down until your thighs are parallel to the floor, knees over ankles.",
        "Hold the position, keeping your back flat against the wall."]),
]

GEAR = {
    "body only": [], "barbell": ["BARBELL"], "e-z curl bar": ["BARBELL"], "dumbbell": ["DUMBBELLS"],
    "cable": ["CABLE"], "machine": ["MACHINE"], "kettlebells": ["KETTLEBELL"], "bands": ["BANDS"],
    "medicine ball": ["OTHER"], "exercise ball": ["OTHER"], "foam roll": ["OTHER"], "other": ["OTHER"], None: ["OTHER"],
}
KIND = {
    "strength": "STRENGTH", "powerlifting": "STRENGTH", "olympic weightlifting": "STRENGTH", "strongman": "STRENGTH",
    "plyometrics": "PLYO", "cardio": "CARDIO", "stretching": "STRETCH",
}
LEVEL = {"beginner": B, "intermediate": I, "expert": A}


def guess_gear(entry):
    gear = list(GEAR[entry.get("equipment")])
    name = entry["name"].lower()
    if gear in (["DUMBBELLS"], ["BARBELL"]) and re.search(r"bench|incline|decline|preacher|lying|seated", name):
        gear.append("BENCH")
    if not gear and re.search(r"pull-?up|chin|hanging", name):
        gear = ["PULL_UP_BAR"]
    if not gear and "dip" in name and "bench" not in name:
        gear = ["OTHER"]
    return gear


def guess_pattern(entry):
    """A best-effort pattern for exercises outside the shortlist, used for 'similar exercise' swaps."""
    if entry["category"] not in ("strength", "powerlifting"):
        return None
    name = entry["name"].lower()
    muscle = (entry["primaryMuscles"] or [None])[0]
    if muscle == "quadriceps":
        if re.search(r"lunge|split|step", name):
            return "LUNGE"
        return "LEG_EXTENSION" if "extension" in name else "SQUAT"
    if muscle in ("hamstrings", "lower back"):
        return "LEG_CURL" if "curl" in name else "HINGE"
    if muscle == "glutes":
        return "GLUTE"
    if muscle == "chest":
        return "PUSH_HORIZONTAL"
    if muscle == "shoulders":
        if re.search(r"press|jerk|push", name):
            return "PUSH_VERTICAL"
        if re.search(r"rear|reverse|face|back fl", name):
            return "REAR_DELT"
        return "SHOULDER_SIDE"
    return {
        "lats": "PULL_VERTICAL", "middle back": "PULL_HORIZONTAL", "biceps": "BICEPS", "triceps": "TRICEPS",
        "calves": "CALF", "abdominals": "CORE",
    }.get(muscle)


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    upstream = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
    by_id = {entry["id"]: entry for entry in upstream}
    missing = sorted((set(STAPLES) | set(ALIASES) | set(HOW) | EXCLUDED) - set(by_id))
    if missing:
        sys.exit(f"Shortlisted ids not found upstream: {missing}")

    out = []
    for entry in upstream:
        if entry["id"] in EXCLUDED:
            continue
        staple = STAPLES.get(entry["id"])
        pattern, gear, rank, level, name = staple if staple else (
            guess_pattern(entry), guess_gear(entry), None, LEVEL[entry["level"]], None)
        out.append({
            "id": entry["id"],
            "name": name or entry["name"].strip(),
            # Whatever upstream files it under, an exercise plans are built from is strength work.
            "kind": "STRENGTH" if staple else KIND[entry["category"]],
            "pattern": pattern,
            "gear": gear,
            "muscles": entry["primaryMuscles"],
            "also": entry["secondaryMuscles"],
            "level": level,
            "rank": rank,
            "timed": entry["id"] in TIMED,
            "aka": ALIASES.get(entry["id"], ""),
            "how": HOW.get(entry["id"]) or [step.strip() for step in entry["instructions"] if step.strip()],
        })
    for ident, name, pattern, gear, rank, level, muscles, also, how in CUSTOM:
        out.append({
            "id": ident, "name": name, "kind": "STRENGTH", "pattern": pattern, "gear": gear, "muscles": muscles,
            "also": also, "level": level, "rank": rank, "timed": ident in TIMED, "aka": "", "how": how,
        })

    without_steps = [e["id"] for e in out if not e["how"]]
    assert not without_steps, f"no instructions for {without_steps}: add them to HOW or to EXCLUDED"
    ids = [e["id"] for e in out]
    assert len(ids) == len(set(ids)), "duplicate exercise ids"
    names = {}
    for e in out:
        names.setdefault(e["name"].lower(), []).append(e["id"])
    clashes = {n: i for n, i in names.items() if len(i) > 1}
    assert not clashes, f"two exercises share a display name: {clashes}"
    # Every pattern must have something a person with no equipment at all can do, or be one
    # that plans treat as optional.
    optional = {"BICEPS", "SHOULDER_SIDE", "REAR_DELT", "LEG_CURL", "LEG_EXTENSION"}
    for pattern in sorted({e["pattern"] for e in out if e["pattern"]} - optional):
        assert any(e["pattern"] == pattern and e["rank"] and not e["gear"] and e["level"] == B for e in out), \
            f"no beginner bodyweight staple for {pattern}"

    out.sort(key=lambda e: e["id"].lower())
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps({"version": SEED_VERSION, "exercises": out}, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    staples = sum(1 for e in out if e["rank"])
    print(f"Wrote {len(out)} exercises ({staples} staples, {sum(1 for e in out if e['pattern'])} with a pattern) to {OUT} "
          f"({OUT.stat().st_size // 1024} KB)")


if __name__ == "__main__":
    main()
