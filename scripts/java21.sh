# Prefer the project JDK without changing the user's global Java selection.
for root in /opt/homebrew/opt/openjdk@21 /usr/local/opt/openjdk@21; do
  if [[ -x "$root/bin/java" ]]; then
    export JAVA_HOME="$root/libexec/openjdk.jdk/Contents/Home"
    break
  fi
done
if [[ -n "${JAVA_HOME:-}" ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
