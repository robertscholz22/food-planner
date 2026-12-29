package io.github.robertscholz22.foodplanner.data.share

/**
 * The Firestore rules for a family library used by both apps: MyHealth's own rules (`members`,
 * `items`) unchanged, plus the `planner` collection every member may edit. The planner rule also
 * enforces "the last edit wins": an older edit can never overwrite a newer one.
 */
object ShareRules {
    fun text(joinCode: String): String {
        require(joinCode.all { it.isLetterOrDigit() }) { "join code must be alphanumeric" }
        return """
            rules_version = '2';
            service cloud.firestore {
              match /databases/{database}/documents {
                function signedIn() {
                  return request.auth != null;
                }
                function member() {
                  return signedIn() && exists(/databases/${'$'}(database)/documents/members/${'$'}(request.auth.uid));
                }
                match /members/{uid} {
                  allow read: if member();
                  allow create, update: if signedIn() && request.auth.uid == uid
                    && request.resource.data.joinCode == '$joinCode'
                    && request.resource.data.name is string
                    && request.resource.data.name.size() <= 40;
                  allow delete: if signedIn() && request.auth.uid == uid;
                }
                match /items/{id} {
                  allow read: if member();
                  allow create: if member()
                    && request.resource.data.ownerUid == request.auth.uid
                    && request.resource.data.payload.size() < 200000;
                  allow update: if member()
                    && resource.data.ownerUid == request.auth.uid
                    && request.resource.data.ownerUid == request.auth.uid
                    && request.resource.data.payload.size() < 200000;
                  allow delete: if member() && resource.data.ownerUid == request.auth.uid;
                }
                // Food Planner: week plan, recipes and shopping lists, edited by every member.
                function plannerDoc() {
                  return request.resource.data.json is string
                    && request.resource.data.json.size() < 200000
                    && request.resource.data.editedAt is int
                    && request.resource.data.deleted is bool
                    && request.resource.data.syncedAt == request.time;
                }
                match /planner/{id} {
                  allow read: if member();
                  allow create: if member() && plannerDoc();
                  allow update: if member() && plannerDoc()
                    && request.resource.data.editedAt >= resource.data.editedAt;
                }
              }
            }
        """.trimIndent() + "\n"
    }
}
