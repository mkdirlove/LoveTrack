#!/usr/bin/env bash
# LoveTrack setup: checks prerequisites, writes local.properties, walks you through the
# Supabase setup, builds the debug APK, and installs it on connected phones over USB.
#
# Usage: scripts/setup.sh [--no-build] [--no-install] [--non-interactive]
set -euo pipefail

cd "$(dirname "$0")/.."

PACKAGE="com.lovetrack.app"
GRADLE_VERSION="8.11.1"
DO_BUILD=1
DO_INSTALL=1
INTERACTIVE=1
[ -t 0 ] || INTERACTIVE=0

for arg in "$@"; do
  case "$arg" in
    --no-build) DO_BUILD=0 ;;
    --no-install) DO_INSTALL=0 ;;
    --non-interactive) INTERACTIVE=0 ;;
    -h|--help) sed -n '2,5p' "$0"; exit 0 ;;
    *) echo "Unknown option: $arg" >&2; exit 2 ;;
  esac
done

say()  { printf '\n\033[1m==> %s\033[0m\n' "$*"; }
ok()   { printf '  \033[32mOK\033[0m   %s\n' "$*"; }
warn() { printf '  \033[33mWARN\033[0m %s\n' "$*"; }
fail() { printf '  \033[31mFAIL\033[0m %s\n' "$*" >&2; exit 1; }

# Set KEY=VALUE in local.properties, replacing an existing line if present.
set_local_prop() {
  local key="$1" value="$2" file="local.properties" tmp
  touch "$file"
  tmp="$(mktemp)"
  grep -v "^${key}=" "$file" > "$tmp" || true
  printf '%s=%s\n' "$key" "$value" >> "$tmp"
  mv "$tmp" "$file"
}

get_local_prop() {
  [ -f local.properties ] && grep "^$1=" local.properties | head -1 | cut -d= -f2- || true
}

# ---------------------------------------------------------------- 1. Java
say "Checking Java (Gradle 8.11 needs JDK 17 or 21)"
pick_java() {
  local candidate major
  # Honor JAVA_HOME if it points to a supported JDK.
  if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    major="$("$JAVA_HOME/bin/java" -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1)"
    case "$major" in 17|21) echo "$JAVA_HOME"; return 0 ;; esac
  fi
  for candidate in /usr/lib/jvm/java-21-openjdk-amd64 /usr/lib/jvm/java-17-openjdk-amd64 \
                   /usr/lib/jvm/temurin-21* /usr/lib/jvm/java-21* /usr/lib/jvm/java-17*; do
    [ -x "$candidate/bin/java" ] && { echo "$candidate"; return 0; }
  done
  return 1
}
if JDK="$(pick_java)"; then
  export JAVA_HOME="$JDK"
  ok "Using JDK at $JAVA_HOME"
else
  command -v java >/dev/null || fail "No Java found. Install JDK 17 or 21 (e.g. sudo apt install openjdk-21-jdk)."
  warn "Could not find JDK 17 or 21; using $(java -version 2>&1 | head -1). The build may fail on newer JDKs."
fi

# ---------------------------------------------------------- 2. Android SDK
say "Checking Android SDK"
SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK_DIR" ] || [ ! -d "$SDK_DIR/platforms" ]; then
  SDK_DIR=""
  for d in "$HOME/Android/Sdk" "$HOME/Android/SDK" "$HOME/Library/Android/sdk"; do
    [ -d "$d/platforms" ] && { SDK_DIR="$d"; break; }
  done
fi
[ -n "$SDK_DIR" ] || fail "Android SDK not found. Install it with Android Studio, then re-run this script."
export ANDROID_HOME="$SDK_DIR"
ok "Android SDK at $SDK_DIR"
set_local_prop sdk.dir "$SDK_DIR"
ok "local.properties has sdk.dir"

# -------------------------------------------------- 3. Supabase (free tier)
say "Supabase setup (free, no Google services)"
SB_URL="$(get_local_prop SUPABASE_URL)"
SB_KEY="$(get_local_prop SUPABASE_ANON_KEY)"

if [ -z "$SB_URL" ] || [ -z "$SB_KEY" ]; then
  cat <<'TEXT'
  In the Supabase dashboard (https://supabase.com, create a free project):
    a. Authentication -> Sign In / Providers -> enable "Anonymous sign-ins"
    b. SQL Editor -> New query -> paste the contents of supabase/schema.sql -> Run
    c. Project Settings -> API -> copy the "Project URL" and the "anon public" key
TEXT
  if [ "$INTERACTIVE" -eq 1 ]; then
    if [ -z "$SB_URL" ]; then
      read -r -p "  Paste SUPABASE_URL (e.g. https://abcd.supabase.co): " SB_URL
      [ -n "$SB_URL" ] && set_local_prop SUPABASE_URL "$SB_URL"
    fi
    if [ -z "$SB_KEY" ]; then
      read -r -s -p "  Paste SUPABASE_ANON_KEY (input hidden): " SB_KEY; echo
      [ -n "$SB_KEY" ] && set_local_prop SUPABASE_ANON_KEY "$SB_KEY"
    fi
  else
    warn "SUPABASE_URL / SUPABASE_ANON_KEY are empty in local.properties. The app will not start."
  fi
else
  ok "SUPABASE_URL and SUPABASE_ANON_KEY set in local.properties"
fi

if [ -f supabase/schema.sql ]; then
  ok "supabase/schema.sql present (run it in the SQL Editor if you haven't yet)"
else
  fail "supabase/schema.sql is missing from the project."
fi

URL_NOW="$(get_local_prop SUPABASE_URL)"
if [ -n "$URL_NOW" ] && command -v curl >/dev/null; then
  code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 "$URL_NOW/auth/v1/health" || true)"
  if [ "$code" = "200" ]; then
    ok "Supabase project is reachable"
  else
    warn "Could not reach $URL_NOW (HTTP ${code:-none}). Check the URL, or whether the free project is paused."
  fi
fi

# ------------------------------------------------------------ 4. Build
APK="app/build/outputs/apk/debug/app-debug.apk"
if [ "$DO_BUILD" -eq 1 ]; then
  say "Building debug APK"
  GRADLE=""
  if [ -x ./gradlew ]; then
    GRADLE="./gradlew"
  elif command -v gradle >/dev/null; then
    say "No Gradle wrapper yet; generating it with the Gradle on your PATH"
    gradle wrapper --gradle-version "$GRADLE_VERSION" >/dev/null
    GRADLE="./gradlew"
  else
    # Fall back to a Gradle distribution cached by Android Studio or a previous wrapper run.
    cached="$(ls -d "$HOME"/.gradle/wrapper/dists/gradle-"$GRADLE_VERSION"-bin/*/gradle-"$GRADLE_VERSION"/bin/gradle 2>/dev/null | head -1 || true)"
    [ -n "$cached" ] && GRADLE="$cached"
  fi
  [ -n "$GRADLE" ] || fail "No Gradle found. Open the project in Android Studio (it syncs Gradle for you) or install Gradle $GRADLE_VERSION."
  "$GRADLE" assembleDebug --no-daemon
  [ -f "$APK" ] || fail "Build finished but $APK is missing."
  ok "Built $APK"
else
  say "Skipping build (--no-build)"
fi

# ----------------------------------------------------------- 5. Install
if [ "$DO_INSTALL" -eq 1 ]; then
  say "Installing on connected phones"
  if ! command -v adb >/dev/null; then
    warn "adb not found. Install platform-tools, or copy $APK to the phones and open it."
  elif [ ! -f "$APK" ]; then
    warn "No APK to install. Build first."
  else
    adb start-server >/dev/null 2>&1 || true
    mapfile -t SERIALS < <(adb devices | awk 'NR>1 && $2=="device" {print $1}')
    if [ "${#SERIALS[@]}" -eq 0 ]; then
      warn "No phones detected. Enable USB debugging on each phone, plug it in, accept the prompt, and re-run."
      warn "Or install manually: adb install -r $APK"
    fi
    for s in "${SERIALS[@]}"; do
      model="$(adb -s "$s" shell getprop ro.product.model 2>/dev/null | tr -d '\r')"
      say "Phone $s (${model:-unknown model})"
      adb -s "$s" install -r "$APK" >/dev/null && ok "Installed" || { warn "Install failed on $s"; continue; }

      # Runtime permissions and battery exemption, granted over adb where the phone allows it.
      for perm in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION ACCESS_BACKGROUND_LOCATION POST_NOTIFICATIONS; do
        if adb -s "$s" shell pm grant "$PACKAGE" "android.permission.$perm" 2>/dev/null; then
          ok "Granted $perm"
        else
          warn "Could not grant $perm over adb; allow it in the app's permission screen"
        fi
      done
      adb -s "$s" shell dumpsys deviceidle whitelist "+$PACKAGE" >/dev/null 2>&1 \
        && ok "Battery optimization turned off for $PACKAGE" \
        || warn "Could not change battery optimization over adb"
      adb -s "$s" shell am start -n "$PACKAGE/.MainActivity" >/dev/null 2>&1 || true
    done
  fi
else
  say "Skipping install (--no-install)"
fi

# ------------------------------------------------------ 6. Manual leftovers
say "Still manual on each phone"
cat <<'TEXT'
  - Location: if the app didn't get "Allow all the time", choose it in the app's permission screen.
  - Samsung: Settings -> Apps -> LoveTrack -> Battery -> Unrestricted. Also turn off
    "Put unused apps to sleep" for LoveTrack.
  - Xiaomi / Redmi / POCO: Settings -> Apps -> Manage apps -> LoveTrack -> Autostart ON,
    and Battery saver -> No restrictions.
  - Other makers: look for "Autostart" or "Background activity" and allow it for LoveTrack.
TEXT

say "Done. Open LoveTrack on both phones; Person A taps 'Create a code' and Person B enters it."
