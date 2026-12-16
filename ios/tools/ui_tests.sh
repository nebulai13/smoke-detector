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
feeder linka linkb outlinka outlinkb lostlogs tapper profiler zoner planner private notifier exporter pusher progressor deutsch deplural english \
audita auditb shota shotb biga bigb deshota deshotb"
new="wrongpw newcomer auditnew shotanew deshotanew biganew"
list=$(for name in $onboarded; do printf 'onboarded:%s,' "$name"; done; for name in $new; do printf 'new:%s,' "$name"; done)
python3 -I "$here/dev_accounts.py" "${list%,}" > "$work/accounts.json"

(while :; do docker exec smoke-detector-api php bin/console mail:send > /dev/null 2>&1 || true; sleep 2; done) &
mails=$!

# What only the Mac can do for a test (`Host` in Support.swift asks by a file, the answer is a file): a notification
# as Apple's service would deliver it, light or dark, and where the app keeps its files. These, nothing else.
host="$work/host"
rm -rf "$host" && mkdir -p "$host"
app=org.example.smokedetector
(while :; do
    for ask in "$host"/*.push "$host"/*.container "$host"/*.light "$host"/*.dark; do
        [ -f "$ask" ] || continue
        case $ask in
            *.push) answer=$(xcrun simctl push "$device" $app "$ask" 2>&1 || true) ;;
            *.light) answer=$(xcrun simctl ui "$device" appearance light 2>&1 || true) ;;
            *.dark) answer=$(xcrun simctl ui "$device" appearance dark 2>&1 || true) ;;
            *.container) answer=$(xcrun simctl get_app_container "$device" $app data 2>&1 || true) ;;
        esac
        rm -f "$ask"
        printf '%s' "$answer" > "$ask.part" && mv "$ask.part" "$ask.answer"
    done
    sleep 0.3
done) &
helper=$!
trap 'kill $mails $helper' EXIT

case $device in
    *-*-*-*-*) destination="platform=iOS Simulator,id=$device" ;;
    *) destination="platform=iOS Simulator,name=$device" ;;
esac
cd "$here/../App"
xcodegen generate --quiet
TEST_RUNNER_SD_ACCOUNTS="$work/accounts.json" TEST_RUNNER_SD_HOST="$host" TEST_RUNNER_SD_SHOTS="${SD_SHOTS:-}" xcodebuild test \
    -project SmokeDetector.xcodeproj -scheme SmokeDetector -destination "$destination" \
    -derivedDataPath "$work/DerivedData" ${only:+-only-testing:SmokeDetectorUITests/$only}
