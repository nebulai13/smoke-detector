#!/bin/sh
# Runs the UI tests of the app (ios/App/UITests) in the simulator against the local development server.
#
#   make serve                                        # in another terminal, from the repository's root
#   ios/tools/ui_tests.sh "iPhone 17"                 # all of them
#   ios/tools/ui_tests.sh "iPhone 17" SocialUITests   # one class (or Class/test_name)
#   SD_SHOTS=/some/folder ios/tools/ui_tests.sh "iPhone 17" ScreenshotUITests
#
# Makes fresh accounts (dev_accounts.py), and sends the waiting mails to the mail catcher every two seconds while the
# tests run (the registration needs it). Development only; everything is at localhost.
set -eu
device=${1:?the name or the id of a simulator}
only=${2:-}
here=$(cd "$(dirname "$0")" && pwd)
work=${SD_WORK:-$(mktemp -d)}
mkdir -p "$work"

onboarded="restarts reinstall leaver logger overlimit checker reader frienda friendb askera askerb duela duelb leaguer \
feeder linka linkb outlinka outlinkb profiler planner private notifier exporter pusher progressor deutsch english \
audita auditb shota shotb deshota deshotb"
new="wrongpw newcomer auditnew shotanew deshotanew"
list=$(for name in $onboarded; do printf 'onboarded:%s,' "$name"; done; for name in $new; do printf 'new:%s,' "$name"; done)
python3 -I "$here/dev_accounts.py" "${list%,}" > "$work/accounts.json"

(while :; do docker exec smoke-detector-api php bin/console mail:send > /dev/null 2>&1 || true; sleep 2; done) &
mails=$!
trap 'kill $mails' EXIT

case $device in
    *-*-*-*-*) destination="platform=iOS Simulator,id=$device" ;;
    *) destination="platform=iOS Simulator,name=$device" ;;
esac
cd "$here/../App"
xcodegen generate --quiet
TEST_RUNNER_SD_ACCOUNTS="$work/accounts.json" TEST_RUNNER_SD_SHOTS="${SD_SHOTS:-}" xcodebuild test \
    -project SmokeDetector.xcodeproj -scheme SmokeDetector -destination "$destination" \
    -derivedDataPath "$work/DerivedData" ${only:+-only-testing:SmokeDetectorUITests/$only}
