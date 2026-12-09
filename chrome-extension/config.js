// Shared Firebase configuration matching the AmarGuard Android and Desktop apps.
// Provisioned project & named Firestore database:
export const SELFGUARD_FIREBASE_CONFIG = {
  projectId: "gen-lang-client-0498950922",
  databaseId: "ai-studio-android-selfguar-0ef93a61-639b-4481-9c31-25c5d7b985ea",
  // Public Firebase Web API Key from Firebase Console -> Project Settings -> General -> Web API Key
  // (Can also be configured in the extension popup Settings drawer if using a custom Firebase project.)
  apiKey: "",
  // Google OAuth 2.0 Web/Chrome Client ID from Google Cloud Console -> Credentials
  // Add https://<YOUR_EXTENSION_ID>.chromiumapp.org/ as an Authorized redirect URI.
  oauthClientId: "215267101570-9q18odt4vh0ja57ci5d5tl2cd8aqk9al.apps.googleusercontent.com",
};

export function firestoreDocumentsBaseUrl(projectId, databaseId) {
  return `https://firestore.googleapis.com/v1/projects/${encodeURIComponent(projectId)}/databases/${encodeURIComponent(databaseId)}/documents`;
}
