// Built-in AmarGuard server configuration (public Firebase client config).
// Matches the AmarGuard Android and Desktop apps out of the box.
// Self-hosters can override these values via GitHub Secrets / .env during release builds.
export const AMARGUARD_FIREBASE_CONFIG = {
  projectId: "gen-lang-client-0498950922",
  databaseId: "ai-studio-android-selfguar-0ef93a61-639b-4481-9c31-25c5d7b985ea",
  apiKey: "AIzaSyDe1L2RBBzizy5yudbX5Cg-ziSwXGpGJvs",
  oauthClientId: "215267101570-9q18odt4vh0ja57ci5d5tl2cd8aqk9al.apps.googleusercontent.com",
};

export function firestoreDocumentsBaseUrl(projectId, databaseId) {
  return `https://firestore.googleapis.com/v1/projects/${encodeURIComponent(projectId)}/databases/${encodeURIComponent(databaseId)}/documents`;
}
