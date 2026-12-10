// What the audit of slice 3 found about the invite link (slice 4 work; findings I1 to I4; tests in
// `InviteLinkAuditTests`, and the changed invite tests of `FriendsTests` and `FriendsAuditTests`). NOT BUILT YET.
//
// - I1: an invite held by `AppModel` belongs to the session it waits for: it is dropped (`heldInvite` `nil`) when the
//   session ends (`logOut()`, `Session.end()`, a refused renewal) or another account signs in than the one it was
//   opened under. Opened while signed out, it waits for the next login; with I3 whoever logs in is asked before
//   anything is sent.
// - I2: a link that arrives while the friends screen is shown is answered then: the view calls
//   `FriendsModel.inviteArrived()` when `AppModel.heldInvite` changes (`onChange`) while the screen is shown (the seam;
//   a hand check that the view does).
// - I3: a code from a LINK is never sent without the user confirming it: `open()` and `inviteArrived()` take the
//   invite (`app.takeInvite()`) and ASK (`question` `.sendInvite(code:)`, its words in `questionWords`); `confirm()`
//   sends it as `send()` does (a code that could not be sent goes into `code`); `keep()` drops it. A broken link still
//   says `friends.linkBroken` and asks nothing. A code the user typed or pasted and sent with `send()` is not asked.
// - I4: the same link delivered twice (two system callbacks) is one question and, after `confirm()`, one request:
//   `openLink` with the code that is held already, or that is being asked about, changes nothing.

extension FriendsModel {
    /// The app was handed an invite link while this screen is shown (I2): takes it and asks (I3).
    public func inviteArrived() async {
        // NOT BUILT YET
    }
}
