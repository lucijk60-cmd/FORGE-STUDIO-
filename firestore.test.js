const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validProjectPayload(uid, now) {
  return {
    userId: uid,
    name: "SaaS Landing Builder",
    description: "Build a responsive SaaS analytics dashboard",
    targetType: "WEB",
    framework: "React + Vite + Tailwind",
    previewStatus: "READY",
    routingMode: "AUTO",
    selectedProviderId: "firebase_ai_logic",
    selectedModel: "gemini-4-hydrogen",
    lastBuildStatus: "SUCCESS",
    lastBuildSummary: "All 4 files verified",
    fileCount: 4,
    taskCount: 3,
    completedTaskCount: 3,
    createdAt: now,
    updatedAt: now,
  };
}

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

test("Unauthenticated users cannot read or write projects or logs", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("projects").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_1").set(validProjectPayload(ALICE_UID, now))
  );
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("auditLogs").get());
});

test("Owner can create, update, and list projects and subcollections with valid Kotlin payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const updated = new Date(Date.now() - 1000);

  const projRef = aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_1");
  await assertSucceeds(projRef.set(validProjectPayload(ALICE_UID, created)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("projects").get());

  await assertSucceeds(
    projRef.update({
      previewStatus: "BUILDING",
      fileCount: 5,
      updatedAt: updated,
    })
  );

  // Reject ghost field / shadow update
  await assertFails(
    projRef.update({
      isAdmin: true,
      updatedAt: updated,
    })
  );

  // Reject createdAt tampering
  await assertFails(
    projRef.update({
      createdAt: updated,
      updatedAt: updated,
    })
  );

  // Create file under project (Parent Gate)
  const fileRef = projRef.collection("files").doc("file_index_html");
  await assertSucceeds(
    fileRef.set({
      userId: ALICE_UID,
      projectId: "proj_1",
      path: "index.html",
      language: "html",
      content: "<html><body>Hello</body></html>",
      version: 1,
      lastModifiedByAgent: "FRONTEND",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Create task and test terminal state locking
  const taskRef = projRef.collection("tasks").doc("task_1");
  await assertSucceeds(
    taskRef.set({
      userId: ALICE_UID,
      projectId: "proj_1",
      title: "Scaffold landing page",
      agentRole: "FRONTEND",
      status: "RUNNING",
      dependencies: [],
      lockedFiles: ["index.html"],
      inputContext: "Create hero section",
      outputSummary: "",
      validationResult: "",
      retryCount: 0,
      providerUsed: "firebase_ai_logic",
      modelUsed: "gemini-4-hydrogen",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    taskRef.update({
      status: "COMPLETED",
      outputSummary: "Generated index.html",
      validationResult: "PASS",
      updatedAt: updated,
    })
  );

  // Completed task must reject further mutation (Terminal State Lock)
  await assertFails(
    taskRef.update({
      status: "PENDING",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Create memory and buildLog
  await assertSucceeds(
    projRef.collection("memories").doc("state").set({
      userId: ALICE_UID,
      projectId: "proj_1",
      originalPrompt: "Build SaaS dashboard",
      architectureDoc: "# Architecture",
      currentPlan: "Step 1: UI",
      dependencyState: "Tailwind CDN",
      knownErrors: "",
      lastSuccessfulBuild: "v1",
      acceptanceCriteria: "Responsive layout",
      handoffCount: 1,
      lastProviderId: "firebase_ai_logic",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    projRef.collection("buildLogs").doc("log_1").set({
      userId: ALICE_UID,
      projectId: "proj_1",
      category: "ROUTER",
      level: "INFO",
      message: "Routed planning to gemini-4-hydrogen",
      providerUsed: "firebase_ai_logic",
      modelUsed: "gemini-4-hydrogen",
      latencyMs: 420,
      createdAt: created,
    })
  );

  // BuildLogs are append-only
  await assertFails(
    projRef.collection("buildLogs").doc("log_1").update({
      message: "Tampered",
    })
  );
});

test("Cross-user access and orphaned child writes are denied", async () => {
  const now = new Date(Date.now() - 2000);
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("users").doc(BOB_UID).collection("projects").doc("bob_proj").set(validProjectPayload(BOB_UID, now));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("projects").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("projects").doc("bob_proj").get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("projects").doc("bob_proj").update({
      name: "Hijacked",
      updatedAt: now,
    })
  );

  // Orphaned file without parent project must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("missing_proj").collection("files").doc("f1").set({
      userId: ALICE_UID,
      projectId: "missing_proj",
      path: "app.js",
      language: "javascript",
      content: "console.log(1);",
      version: 1,
      lastModifiedByAgent: "FRONTEND",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Future timestamp tampering must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("future_proj").set(
      validProjectPayload(ALICE_UID, new Date(Date.now() + 60000))
    )
  );
});
