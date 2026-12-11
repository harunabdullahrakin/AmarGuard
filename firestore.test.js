const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_selfguard_123";
const BOB_UID = "bob_selfguard_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validProfilePayload(uid, ts = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    displayName: "Alex Focus",
    email: "alex@example.com",
    shieldEnabled: true,
    blockYoutubeShorts: true,
    blockFacebookReels: true,
    blockInstagramReels: true,
    blockTiktok: true,
    blockSnapchatSpotlight: false,
    strictModeActive: false,
    masterLockUntilMs: 0,
    calmModeActive: false,
    calmModeUntilMs: 0,
    calmPreventExit: true,
    dnsFilterProfile: "CLEANBROWSING_FAMILY",
    warningThreshold: 3,
    lockdownDurationMinutes: 5,
    streakStartMs: Date.now() - 86400000,
    bestStreakDays: 4,
    totalBlocksCount: 12,
    lastSyncedDeviceName: "Pixel 9",
    lastSyncedPlatform: "ANDROID",
    createdAt: ts,
    updatedAt: ts,
  };
}

function validWebRulePayload(uid, ts = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    pattern: "reddit.com",
    ruleType: "DOMAIN",
    category: "Custom",
    enabled: true,
    lockedUntilMs: 0,
    createdAtMs: Date.now() - 5000,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validLockedAppPayload(uid, ts = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    platform: "ANDROID",
    appIdentifier: "com.instagram.android",
    appName: "Instagram",
    locked: true,
    lockedUntilMs: Date.now() + 86400000,
    strictLocked: true,
    blockReinstall: true,
    unlockCooldownMinutes: 15,
    createdAtMs: Date.now() - 5000,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validDevicePayload(uid, ts = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    deviceName: "Pixel 9 Pro",
    platform: "ANDROID",
    appVersion: "1.0",
    shieldActive: true,
    lastSeenMs: Date.now() - 1000,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validEventPayload(uid, ts = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    platform: "CHROME_EXTENSION",
    deviceName: "Chrome on Windows",
    eventType: "WEB_BLOCKED",
    title: "Blocked Website",
    detail: "reddit.com blocked by AmarGuard Chrome Extension",
    timestampMs: Date.now() - 1000,
    createdAt: ts,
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

test("Unauthenticated user cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("web_rules").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("locked_apps").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("devices").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("events").get()
  );
});

test("User profile create, partial update, and security guards", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  // Owner create succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID, created))
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());

  // Listing all users is forbidden (PII protection)
  await assertFails(aliceDb.collection("users").get());

  // Cross-user read & write rejected
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({ shieldEnabled: false })
  );

  // Valid partial update succeeds (preserves createdAt and userId)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      blockYoutubeShorts: false,
      blockSemiNudeContent: true,
      blockNudeContent: true,
      visualShieldMode: "BLUR_AND_BLOCK",
      visualSensitivity: "STRICT",
      parentEmergencyEmail: "parent@example.com",
      parentEmergencyEmailLocked: true,
      emergencyUnlockCodeHash: "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
      emergencyUnlockSalt: "a1b2c3d4e5f60718",
      emergencyUnlockExpiresAtMs: Date.now() + 900000,
      emergencyUnlockAttempts: 0,
      lastSyncedPlatform: "WINDOWS",
      lastSyncedDeviceName: "Workstation PC",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Invalid visual mode rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      visualShieldMode: "INVALID_MODE",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Shadow update with ghost field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Mutating immutable createdAt rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Tampered future timestamp rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      shieldEnabled: false,
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Invalid bounds rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      warningThreshold: 99,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Valid timezone-aware exact time-based schedule update succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      scheduleEnabled: true,
      scheduleStartMinutes: 14 * 60 + 30,
      scheduleEndMinutes: 17 * 60 + 45,
      scheduleDaysMask: 62,
      scheduleTimeZoneId: "Asia/Dhaka",
      scheduleBlockOnlyDuringWindow: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Invalid schedule bounds rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      scheduleStartMinutes: 1500,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      scheduleDaysMask: 0,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("web_rules subcollection: owner CRUD, list, and anti-spoofing", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  // Empty subcollection list succeeds for owner
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("web_rules").get()
  );

  // Create rule without @DocumentId `id` field succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("web_rules")
      .doc("domain_reddit_com")
      .set(validWebRulePayload(ALICE_UID, created))
  );

  // Reject payload containing extra `id` field
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("web_rules")
      .doc("domain_bad")
      .set({
        id: "domain_bad",
        ...validWebRulePayload(ALICE_UID, created),
      })
  );

  // Partial update succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("web_rules")
      .doc("domain_reddit_com")
      .update({
        enabled: false,
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Cross-user read/list/delete rejected
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("web_rules").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("web_rules")
      .doc("domain_reddit_com")
      .delete()
  );

  // Owner delete succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("web_rules")
      .doc("domain_reddit_com")
      .delete()
  );
});

test("locked_apps subcollection: Android & Windows locks and immutability", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("locked_apps")
      .doc("android_com_instagram_android")
      .set(validLockedAppPayload(ALICE_UID, created))
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("locked_apps")
      .doc("win_discord_exe")
      .set({
        ...validLockedAppPayload(ALICE_UID, created),
        platform: "WINDOWS",
        appIdentifier: "discord.exe",
        appName: "Discord",
      })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("locked_apps")
      .doc("mac_discord")
      .set({
        ...validLockedAppPayload(ALICE_UID, created),
        platform: "MACOS",
        appIdentifier: "Discord",
        appName: "Discord",
      })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("locked_apps")
      .doc("linux_steam")
      .set({
        ...validLockedAppPayload(ALICE_UID, created),
        platform: "LINUX",
        appIdentifier: "steam",
        appName: "Steam",
      })
  );

  // Owner list succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("locked_apps").get()
  );

  // Partial update on mutable fields succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("locked_apps")
      .doc("android_com_instagram_android")
      .update({
        lockedUntilMs: Date.now() + 172800000,
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Mutating immutable platform rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("locked_apps")
      .doc("android_com_instagram_android")
      .update({
        platform: "WINDOWS",
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Cross-user access denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("locked_apps").get()
  );
});

test("devices and events subcollections: heartbeat sync & append-only events", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  // Device registration + heartbeat update
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("dev_pixel9_abc")
      .set(validDevicePayload(ALICE_UID, created))
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("dev_macbook_pro")
      .set({
        ...validDevicePayload(ALICE_UID, created),
        deviceName: "MacBook Pro",
        platform: "MACOS",
      })
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("dev_ubuntu_workstation")
      .set({
        ...validDevicePayload(ALICE_UID, created),
        deviceName: "Ubuntu Workstation",
        platform: "LINUX",
      })
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("dev_pixel9_abc")
      .update({
        shieldActive: true,
        lastSeenMs: Date.now(),
        updatedAt: new Date(Date.now() - 1000),
      })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devices").get()
  );

  // Append-only events
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("events")
      .doc("evt_chrome_1")
      .set(validEventPayload(ALICE_UID, created))
  );
  // Events cannot be updated (immutable audit trail)
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("events")
      .doc("evt_chrome_1")
      .update({
        title: "Tampered",
      })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("events").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("events").get()
  );
});
