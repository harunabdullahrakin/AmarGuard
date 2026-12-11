import { firestoreDocumentsBaseUrl } from "./config.js";

const NETWORK_TIMEOUT_MS = 15_000;

async function fetchWithTimeout(url, options = {}, timeoutMs = NETWORK_TIMEOUT_MS) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(url, { ...options, signal: controller.signal });
  } catch (err) {
    if (err?.name === "AbortError") {
      throw new Error("Connection timed out. Check your internet connection.");
    }
    throw new Error("Network unavailable. Check your internet connection.");
  } finally {
    clearTimeout(timer);
  }
}

async function safeJson(res) {
  try {
    return await res.json();
  } catch {
    return {};
  }
}

/**
 * Deterministic safe Firestore document ID matching `^[a-zA-Z0-9_\-]+$` (max 120 chars),
 * aligned with Android CloudDocIds.kt and firestore.rules.
 */
export async function buildSafeDocId(raw, prefix) {
  const normalized = String(raw || "").trim().toLowerCase();
  const cleaned = normalized
    .replace(/[^a-z0-9_-]/g, "_")
    .replace(/^_+|_+$/g, "")
    .slice(0, 48);
  const hashBuffer = await crypto.subtle.digest(
    "SHA-256",
    new TextEncoder().encode(normalized)
  );
  const hashHex = Array.from(new Uint8Array(hashBuffer).slice(0, 6))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
  const base = cleaned ? `${prefix}_${cleaned}_${hashHex}` : `${prefix}_${hashHex}`;
  return base.slice(0, 120);
}

export function buildWebRuleDocId(ruleType, pattern) {
  return buildSafeDocId(`${String(ruleType).toUpperCase()}_${String(pattern).trim().toLowerCase()}`, "rule");
}

/**
 * Start a Google OAuth 2.0 authorization code flow through Firebase Identity Toolkit.
 * Uses Firebase's own authorized redirect URI (https://<projectId>.firebaseapp.com/__/auth/handler),
 * preventing redirect_uri_mismatch across unpacked and Web Store Chrome Extensions.
 */
export async function createGoogleAuthUri(apiKey, continueUri) {
  const res = await fetchWithTimeout(
    `https://identitytoolkit.googleapis.com/v1/accounts:createAuthUri?key=${encodeURIComponent(apiKey)}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        providerId: "google.com",
        continueUri,
        authFlowType: "CODE_FLOW",
        oauthScope: "openid email profile",
        customParameter: { prompt: "select_account" },
      }),
    }
  );
  const data = await safeJson(res);
  if (!res.ok || !data.authUri || !data.sessionId) {
    throw new Error(data?.error?.message || "Could not start Google Sign-In.");
  }
  const parsed = new URL(data.authUri);
  const host = parsed.hostname.toLowerCase();
  if (
    parsed.protocol !== "https:" ||
    !(host === "accounts.google.com" || host.endsWith(".google.com") || host.endsWith(".firebaseapp.com"))
  ) {
    throw new Error("Received an unexpected Google Sign-In URL.");
  }
  return {
    authUri: data.authUri,
    sessionId: data.sessionId,
  };
}

/**
 * Exchange the redirected Firebase auth handler callback URL + sessionId for a Firebase Auth session.
 */
export async function signInWithAuthCallback(apiKey, requestUri, sessionId) {
  const res = await fetchWithTimeout(
    `https://identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key=${encodeURIComponent(apiKey)}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        requestUri,
        sessionId,
        returnIdpCredential: true,
        returnSecureToken: true,
      }),
    }
  );
  const data = await safeJson(res);
  if (!res.ok || !data.localId || !data.idToken || !data.refreshToken) {
    throw new Error(data?.error?.message || "Firebase Google Sign-In failed");
  }
  return {
    uid: data.localId,
    email: data.email || "",
    displayName: data.displayName || data.fullName || "AmarGuard User",
    photoUrl: data.photoUrl || "",
    idToken: data.idToken,
    refreshToken: data.refreshToken,
    expiresAtMs: Date.now() + Number(data.expiresIn || 3600) * 1000 - 60_000,
  };
}

/**
 * Exchange a Google OAuth ID token for a Firebase Auth session (idToken + refreshToken + localId).
 */
export async function signInWithGoogleIdToken(apiKey, googleIdToken, requestUri) {
  const res = await fetchWithTimeout(
    `https://identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key=${encodeURIComponent(apiKey)}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        postBody: `id_token=${encodeURIComponent(googleIdToken)}&providerId=google.com`,
        requestUri,
        returnIdpCredential: true,
        returnSecureToken: true,
      }),
    }
  );
  const data = await safeJson(res);
  if (!res.ok) {
    throw new Error(data?.error?.message || "Firebase Google Sign-In failed");
  }
  return {
    uid: data.localId,
    email: data.email || "",
    displayName: data.displayName || data.fullName || "AmarGuard User",
    photoUrl: data.photoUrl || "",
    idToken: data.idToken,
    refreshToken: data.refreshToken,
    expiresAtMs: Date.now() + Number(data.expiresIn || 3600) * 1000 - 60_000,
  };
}

export async function refreshFirebaseToken(apiKey, refreshToken) {
  const res = await fetchWithTimeout(
    `https://securetoken.googleapis.com/v1/token?key=${encodeURIComponent(apiKey)}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: `grant_type=refresh_token&refresh_token=${encodeURIComponent(refreshToken)}`,
    }
  );
  const data = await safeJson(res);
  if (!res.ok) {
    throw new Error(data?.error?.message || "Failed to refresh Google session");
  }
  return {
    idToken: data.id_token,
    refreshToken: data.refresh_token,
    expiresAtMs: Date.now() + Number(data.expires_in || 3600) * 1000 - 60_000,
  };
}

function toFirestoreValue(val) {
  if (typeof val === "boolean") return { booleanValue: val };
  if (typeof val === "number") {
    return Number.isInteger(val)
      ? { integerValue: String(val) }
      : { doubleValue: val };
  }
  if (typeof val === "string") return { stringValue: val };
  return { nullValue: null };
}

function fromFirestoreValue(v) {
  if (!v || typeof v !== "object") return null;
  if ("booleanValue" in v) return Boolean(v.booleanValue);
  if ("integerValue" in v) return Number(v.integerValue);
  if ("doubleValue" in v) return Number(v.doubleValue);
  if ("stringValue" in v) return v.stringValue;
  if ("timestampValue" in v) return v.timestampValue;
  return null;
}

export function decodeDocument(doc) {
  if (!doc || !doc.fields) return null;
  const out = {};
  for (const [k, v] of Object.entries(doc.fields)) {
    out[k] = fromFirestoreValue(v);
  }
  out._docId = doc.name ? doc.name.split("/").pop() : "";
  return out;
}

export async function firestoreGet(config, idToken, docPath) {
  const url = `${firestoreDocumentsBaseUrl(config.projectId, config.databaseId)}/${docPath}`;
  const res = await fetchWithTimeout(url, {
    headers: { Authorization: `Bearer ${idToken}` },
  });
  if (res.status === 404) return null;
  const data = await safeJson(res);
  if (!res.ok) throw new Error(data?.error?.message || `Firestore GET failed (${res.status})`);
  return decodeDocument(data);
}

export async function firestoreList(config, idToken, collectionPath) {
  const baseUrl = `${firestoreDocumentsBaseUrl(config.projectId, config.databaseId)}/${collectionPath}`;
  const results = [];
  let pageToken = "";
  for (let page = 0; page < 10; page++) {
    const query = pageToken
      ? `?pageSize=200&pageToken=${encodeURIComponent(pageToken)}`
      : "?pageSize=200";
    const res = await fetchWithTimeout(`${baseUrl}${query}`, {
      headers: { Authorization: `Bearer ${idToken}` },
    });
    if (res.status === 404) return results;
    const data = await safeJson(res);
    if (!res.ok) throw new Error(data?.error?.message || `Firestore LIST failed (${res.status})`);
    const docs = (data.documents || []).map(decodeDocument).filter(Boolean);
    results.push(...docs);
    if (!data.nextPageToken) break;
    pageToken = data.nextPageToken;
  }
  return results;
}

/**
 * Commit a create or partial update with serverTimestamp (REQUEST_TIME) transforms
 * so Firestore security rules (`is timestamp && <= request.time`) always validate cleanly.
 */
export async function firestoreCommitWrite(
  config,
  idToken,
  docPath,
  fieldsMap,
  { isCreate = false, includeCreatedAt = false } = {}
) {
  const baseUrl = `https://firestore.googleapis.com/v1/projects/${encodeURIComponent(config.projectId)}/databases/${encodeURIComponent(config.databaseId)}/documents:commit`;
  const fullName = `projects/${config.projectId}/databases/${config.databaseId}/documents/${docPath}`;

  const encodedFields = {};
  const fieldPaths = [];
  for (const [k, v] of Object.entries(fieldsMap)) {
    if (v === undefined || v === null) continue;
    encodedFields[k] = toFirestoreValue(v);
    fieldPaths.push(k);
  }

  const fieldTransforms = [
    { fieldPath: "updatedAt", setToServerValue: "REQUEST_TIME" },
  ];
  if (includeCreatedAt) {
    fieldTransforms.push({ fieldPath: "createdAt", setToServerValue: "REQUEST_TIME" });
  }

  const writeOp = {
    update: {
      name: fullName,
      fields: encodedFields,
    },
    updateTransforms: fieldTransforms,
  };
  if (!isCreate) {
    writeOp.updateMask = { fieldPaths };
    writeOp.currentDocument = { exists: true };
  }

  const res = await fetchWithTimeout(baseUrl, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${idToken}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({ writes: [writeOp] }),
  });
  const data = await safeJson(res);
  if (!res.ok) {
    const err = new Error(data?.error?.message || `Firestore commit failed (${res.status})`);
    err.status = res.status;
    throw err;
  }
  return data;
}

/**
 * Upsert a Firestore document safely with create->update fallback so immutable
 * `createdAt` rules never fail on race conditions or stale reads.
 */
export async function firestoreUpsert(config, idToken, docPath, updateFields, createOnlyFields = {}) {
  const existing = await firestoreGet(config, idToken, docPath);
  if (existing) {
    return firestoreCommitWrite(config, idToken, docPath, updateFields, {
      isCreate: false,
      includeCreatedAt: false,
    });
  }
  try {
    return await firestoreCommitWrite(
      config,
      idToken,
      docPath,
      { ...createOnlyFields, ...updateFields },
      { isCreate: true, includeCreatedAt: true }
    );
  } catch (err) {
    const msg = String(err?.message || "").toUpperCase();
    if (
      err?.status === 403 ||
      err?.status === 409 ||
      msg.includes("ALREADY_EXISTS") ||
      msg.includes("PERMISSION_DENIED")
    ) {
      return firestoreCommitWrite(config, idToken, docPath, updateFields, {
        isCreate: false,
        includeCreatedAt: false,
      });
    }
    throw err;
  }
}

export async function firestoreDelete(config, idToken, docPath) {
  const url = `${firestoreDocumentsBaseUrl(config.projectId, config.databaseId)}/${docPath}`;
  const res = await fetchWithTimeout(url, {
    method: "DELETE",
    headers: { Authorization: `Bearer ${idToken}` },
  });
  if (!res.ok && res.status !== 404) {
    const data = await safeJson(res);
    throw new Error(data?.error?.message || `Firestore DELETE failed (${res.status})`);
  }
}
