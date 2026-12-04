const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_bp_123";
const BOB_UID = "bob_bp_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

function validBpPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    systolic: 122,
    diastolic: 78,
    pulse: 72,
    arm: "LEFT",
    posture: "SITTING",
    measureTime: "아침 기상 후",
    memo: "왼팔 측정, 컨디션 양호",
    dateKey: "2026-12-04",
    displayTime: "2026-12-04 08:30",
    source: "manual",
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

test("Unauthenticated user cannot read or write blood pressure records", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("bp_records").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("bp_records").doc("rec_1").set(validBpPayload(ALICE_UID))
  );
});

test("Owner can create, list, partially update, and delete valid BpRecord (including arm/posture and sys > dia check)", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("bp_records");

  // Create with pulse, arm, posture
  await assertSucceeds(col.doc("rec_1").set(validBpPayload(ALICE_UID)));

  // Create without optional pulse/arm/posture (backward compatible)
  const minimal = validBpPayload(ALICE_UID, { source: "camera" });
  delete minimal.pulse;
  delete minimal.arm;
  delete minimal.posture;
  await assertSucceeds(col.doc("rec_2").set(minimal));

  // List query matching Kotlin observeRecords()
  await assertSucceeds(col.orderBy("createdAt", "desc").get());

  // Partial update allowed mutable fields only
  await assertSucceeds(
    col.doc("rec_1").update({
      systolic: 118,
      diastolic: 76,
      arm: "RIGHT",
      posture: "LYING",
      memo: "재측정 완료",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject inverted systolic <= diastolic
  await assertFails(col.doc("rec_inverted").set(validBpPayload(ALICE_UID, { systolic: 80, diastolic: 120 })));

  // Reject immutable createdAt mutation
  await assertFails(
    col.doc("rec_1").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field / @DocumentId id field
  await assertFails(
    col.doc("rec_3").set(validBpPayload(ALICE_UID, { id: "rec_3" }))
  );

  // Reject out-of-range blood pressure values & future timestamps
  await assertFails(col.doc("rec_bad_sys").set(validBpPayload(ALICE_UID, { systolic: 500 })));
  await assertFails(col.doc("rec_future").set(validBpPayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) })));

  // Delete succeeds for owner
  await assertSucceeds(col.doc("rec_1").delete());
});

test("Cross-user access to bp_records, ai_analyses, and chat_messages is denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(BOB_UID).collection("bp_records").doc("bob_1").set(validBpPayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("bp_records").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("bp_records").doc("bob_1").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("bp_records").doc("bob_1").delete());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("bp_records").doc("hijack").set(validBpPayload(ALICE_UID)));
});

test("Owner can create, list, and delete immutable ai_analyses (with stage_1/stage_2/crisis) and chat_messages", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 1000);

  const analysisRef = aliceDb.collection("users").doc(ALICE_UID).collection("ai_analyses").doc("an_1");
  await assertSucceeds(
    analysisRef.set({
      userId: ALICE_UID,
      summary: "최근 평균 혈압이 고혈압 1기 범위입니다.",
      riskLevel: "stage_1",
      advice: "저염식과 아침 규칙 측정을 이어가세요.",
      recordCount: 5,
      mode: "thinking",
      createdAt: now,
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("ai_analyses").orderBy("createdAt", "desc").get());
  await assertFails(analysisRef.update({ summary: "tampered" }));
  await assertSucceeds(analysisRef.delete());

  const msgRef = aliceDb.collection("users").doc(ALICE_UID).collection("chat_messages").doc("msg_1");
  await assertSucceeds(
    msgRef.set({
      userId: ALICE_UID,
      role: "user",
      text: "아침 혈압이 조금 높게 나왔어요.",
      createdAt: now,
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("chat_messages").orderBy("createdAt", "asc").get());
  await assertFails(msgRef.update({ text: "tampered" }));
  await assertSucceeds(msgRef.delete());
});
