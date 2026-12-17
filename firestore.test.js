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
const CHARLIE_UID = "charlie_789";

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

test("Unauthenticated users are denied reads and writes on all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("trips").get());
  await assertFails(unauthDb.collection("trip_invites").doc("JLH7K9").get());
  await assertFails(
    unauthDb.collection("trips").doc("trip_1").set({
      ownerId: ALICE_UID,
      memberUids: [ALICE_UID],
      memberNames: { [ALICE_UID]: "Alice" },
      title: "Bali",
      destination: "Ubud",
      startDateEpochDay: 20000,
      endDateEpochDay: 20003,
      budgetAmount: 3000000,
      currency: "IDR",
      inviteCode: "JLH7K9",
      offlineDownloaded: true,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("User profile isolation and schema enforcement", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      preferredLanguage: "id",
      darkModePreference: "AUTO",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredLanguage: "en",
      darkModePreference: "DARK",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user read/write must fail
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Ghost field and invalid enum must fail
  await assertFails(
    bobDb.collection("users").doc(BOB_UID).set({
      userId: BOB_UID,
      displayName: "Bob",
      preferredLanguage: "invalid_lang",
      darkModePreference: "AUTO",
      isAdmin: true,
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Trip creation, invite lookup, friend join, and member-scoped queries", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("trips").doc("trip_1").set({
      ownerId: ALICE_UID,
      memberUids: [ALICE_UID],
      memberNames: { [ALICE_UID]: "Alice" },
      title: "Explore Bali",
      destination: "Ubud, Bali",
      startDateEpochDay: 20050,
      endDateEpochDay: 20053,
      budgetAmount: 5000000,
      currency: "IDR",
      inviteCode: "JLH7K9",
      offlineDownloaded: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("trip_invites").doc("JLH7K9").set({
      tripId: "trip_1",
      tripTitle: "Explore Bali",
      destination: "Ubud, Bali",
      ownerId: ALICE_UID,
      createdAt: now,
    })
  );

  // Listing trip_invites is forbidden; direct get by invite code succeeds
  await assertFails(bobDb.collection("trip_invites").get());
  await assertSucceeds(bobDb.collection("trip_invites").doc("JLH7K9").get());

  // Unfiltered trips list fails; memberUids array-contains succeeds
  await assertFails(aliceDb.collection("trips").get());
  await assertSucceeds(
    aliceDb.collection("trips").where("memberUids", "array-contains", ALICE_UID).get()
  );

  // Bob joins trip_1 via valid invite code
  await assertSucceeds(
    bobDb.collection("trips").doc("trip_1").update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Non-member Charlie cannot read trip_1
  await assertFails(charlieDb.collection("trips").doc("trip_1").get());
});

test("Itinerary stops, memories, expenses, and live locations parity & security", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("trips").doc("trip_1").set({
      ownerId: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      title: "Bali",
      destination: "Ubud",
      startDateEpochDay: 20050,
      endDateEpochDay: 20053,
      budgetAmount: 5000000,
      currency: "IDR",
      inviteCode: "JLH7K9",
      offlineDownloaded: true,
      createdAt: now,
      updatedAt: now,
    });
  });

  // Stop create & update (no @DocumentId `id` field)
  await assertSucceeds(
    aliceDb.collection("trips").doc("trip_1").collection("stops").doc("stop_1").set({
      userId: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      dayNumber: 1,
      dateEpochDay: 20050,
      timeLabel: "09:00",
      title: "Campuhan Ridge Walk",
      category: "Nature",
      notes: "Morning walk",
      latitude: -8.503,
      longitude: 115.254,
      estimatedCost: 0,
      visited: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject payload containing `id` field
  await assertFails(
    aliceDb.collection("trips").doc("trip_1").collection("stops").doc("stop_bad").set({
      id: "stop_bad",
      userId: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      dayNumber: 1,
      dateEpochDay: 20050,
      timeLabel: "10:00",
      title: "Bad Stop",
      category: "Nature",
      notes: "",
      latitude: -8.5,
      longitude: 115.2,
      estimatedCost: 0,
      visited: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob (member) can toggle visited and query with memberUids filter
  await assertSucceeds(
    bobDb.collection("trips").doc("trip_1").collection("stops").doc("stop_1").update({
      visited: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    bobDb.collection("trips").doc("trip_1").collection("stops")
      .where("memberUids", "array-contains", BOB_UID).get()
  );
  // Unfiltered list fails
  await assertFails(bobDb.collection("trips").doc("trip_1").collection("stops").get());
  // Charlie (non-member) cannot get stop_1 or query Bob's stops
  await assertFails(
    charlieDb.collection("trips").doc("trip_1").collection("stops").doc("stop_1").get()
  );
  await assertFails(
    charlieDb.collection("trips").doc("trip_1").collection("stops")
      .where("memberUids", "array-contains", BOB_UID).get()
  );

  // Memory entry (without optional photoUrl)
  await assertSucceeds(
    aliceDb.collection("trips").doc("trip_1").collection("memories").doc("mem_1").set({
      userId: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      authorName: "Alice",
      dateEpochDay: 20050,
      title: "Sunrise at Campuhan",
      note: "So peaceful!",
      locationName: "Ubud",
      mood: "Serene",
      latitude: -8.503,
      longitude: 115.254,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Expense & Split Bill settle
  await assertSucceeds(
    aliceDb.collection("trips").doc("trip_1").collection("expenses").doc("exp_1").set({
      userId: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      title: "Lunch at Warung",
      merchant: "Warung Biah",
      category: "Food",
      amount: 200000,
      currency: "IDR",
      paidByUid: ALICE_UID,
      paidByName: "Alice",
      splitAmongUids: [ALICE_UID, BOB_UID],
      settledUids: [],
      dateEpochDay: 20050,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    bobDb.collection("trips").doc("trip_1").collection("expenses").doc("exp_1").update({
      settledUids: [BOB_UID],
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Live collaborator location (only own UID doc)
  await assertSucceeds(
    bobDb.collection("trips").doc("trip_1").collection("locations").doc(BOB_UID).set({
      userId: BOB_UID,
      memberUids: [ALICE_UID, BOB_UID],
      displayName: "Bob",
      latitude: -8.505,
      longitude: 115.260,
      statusMessage: "Near Ubud Market",
      sharing: true,
      updatedAt: now,
    })
  );
  await assertFails(
    charlieDb.collection("trips").doc("trip_1").collection("locations").doc(BOB_UID).get()
  );
});
