#!/bin/bash
set -e
export DEBIAN_FRONTEND=noninteractive
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
mkdir -p /root/.local/bin /root/.local/share /root/.local/opt /root/.mint /root/minecraft-dev /root/Desktop
if [ -f /root/.mint/installed-v1 ]; then
  echo "apps already in the saved state"
else
  apt-get update -qq
  apt-get install -y -qq --no-install-recommends curl ca-certificates wget tar unzip xz-utils python3 git file >/dev/null
  if [ ! -x /root/.local/share/code/bin/code ]; then
    curl -fsSL "https://update.code.visualstudio.com/latest/linux-x64/stable" -o /tmp/vscode.tar.gz
    mkdir -p /root/.local/share/code
    tar -xzf /tmp/vscode.tar.gz -C /root/.local/share/code --strip-components=1
    rm -f /tmp/vscode.tar.gz
  fi
  if [ ! -x /root/.local/share/brave/opt/brave.com/brave/brave-browser ]; then
    PKG=$(curl -fsSL https://brave-browser-apt-release.s3.brave.com/dists/stable/main/binary-amd64/Packages | awk '/^Filename: /{print $2; exit}')
    if [ -n "$PKG" ]; then
      curl -fsSL "https://brave-browser-apt-release.s3.brave.com/$PKG" -o /tmp/brave.deb
      mkdir -p /root/.local/share/brave
      dpkg-deb -x /tmp/brave.deb /root/.local/share/brave
      rm -f /tmp/brave.deb
    fi
  fi
  if [ ! -x /root/.local/share/prism/squashfs-root/AppRun ]; then
    PURL=$(curl -fsSL "https://api.github.com/repos/PrismLauncher/PrismLauncher/releases/latest" | python3 -c "import sys,json
try:
  d=json.load(sys.stdin)
  print(next((a['browser_download_url'] for a in d.get('assets',[]) if a['name'].endswith('Linux-x86_64.AppImage')), ''))
except Exception:
  print('')")
    if [ -n "$PURL" ]; then
      curl -fsSL "$PURL" -o /tmp/prism.AppImage
      chmod +x /tmp/prism.AppImage
      mkdir -p /root/.local/share/prism
      (cd /root/.local/share/prism && /tmp/prism.AppImage --appimage-extract >/dev/null 2>&1) || true
      rm -f /tmp/prism.AppImage
    fi
  fi
  if [ ! -x /root/.local/jdk/bin/java ]; then
    curl -fsSL "https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jdk/hotspot/normal/eclipse" -o /tmp/jdk.tar.gz
    mkdir -p /root/.local/jdk
    tar -xzf /tmp/jdk.tar.gz -C /root/.local/jdk --strip-components=1
    rm -f /tmp/jdk.tar.gz
  fi
  if [ ! -x /root/.local/gradle/bin/gradle ]; then
    curl -fsSL "https://services.gradle.org/distributions/gradle-8.9-bin.zip" -o /tmp/gradle.zip
    mkdir -p /root/.local/gradle
    unzip -q /tmp/gradle.zip -d /tmp/gradle_x
    cp -r /tmp/gradle_x/gradle-8.9/. /root/.local/gradle/
    rm -rf /tmp/gradle.zip /tmp/gradle_x
  fi
  cat > /root/.local/bin/code <<'EOF'
#!/bin/bash
exec /root/.local/share/code/bin/code --no-sandbox "$@"
EOF
  cat > /root/.local/bin/brave <<'EOF'
#!/bin/bash
exec /root/.local/share/brave/opt/brave.com/brave/brave-browser --no-sandbox --disable-gpu --user-data-dir=/root/.config/BraveSoftware/Brave-Browser "$@"
EOF
  cat > /root/.local/bin/wa-web <<'EOF'
#!/bin/bash
export DISPLAY="${DISPLAY:-:99}"
exec /root/.local/share/brave/opt/brave.com/brave/brave-browser --no-sandbox --disable-gpu --user-data-dir=/root/.config/BraveSoftware/Brave-Browser --load-extension=/root/.mint/wa-readonly "https://web.whatsapp.com" "$@" >/dev/null 2>&1 &
EOF
  cat > /root/.local/bin/prism <<'EOF'
#!/bin/bash
exec /root/.local/share/prism/squashfs-root/AppRun "$@"
EOF
  cat > /root/.local/bin/gradle-mc <<'EOF'
#!/bin/bash
cd /root/minecraft-dev && exec /root/.local/gradle/bin/gradle "$@"
EOF
  chmod +x /root/.local/bin/code /root/.local/bin/brave /root/.local/bin/wa-web /root/.local/bin/prism /root/.local/bin/gradle-mc
  make_desktop() {
    printf '[Desktop Entry]\nType=Application\nName=%s\nExec=%s\nTerminal=false\n' "$2" "$3" > "/root/Desktop/$1.desktop"
    chmod +x "/root/Desktop/$1.desktop"
  }
  make_desktop brave "Brave" "/root/.local/bin/brave"
  make_desktop code "VS Code" "/root/.local/bin/code"
  make_desktop prism "Prism Launcher" "/root/.local/bin/prism"
  make_desktop whatsapp-readonly "WhatsApp Web (read only)" "/root/.local/bin/wa-web"
  cat > /root/minecraft-dev/settings.gradle <<'EOF'
pluginManagement {
    repositories {
        maven { url 'https://maven.fabricmc.net/' }
        gradlePluginPortal()
    }
}
rootProject.name = 'minecraft-dev'
EOF
  cat > /root/minecraft-dev/build.gradle <<'EOF'
plugins {
    id 'fabric-loom' version '1.7-SNAPSHOT'
    id 'java'
}
version = '0.1.0'
group = 'com.ace.example'
base { archivesName = 'example-mod' }
repositories { mavenCentral() }
dependencies {
    minecraft "com.mojang:minecraft:1.21.1"
    mappings "net.fabricmc:yarn:1.21.1+build.3:v2"
    modImplementation "net.fabricmc:fabric-loader:0.16.5"
    modImplementation "net.fabricmc.fabric-api:fabric-api:0.102.1+1.21.1"
}
java {
    withSourcesJar()
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}
tasks.withType(JavaCompile).configureEach { options.release = 21 }
EOF
  cat > /root/minecraft-dev/gradle.properties <<'EOF'
org.gradle.jvmargs=-Xmx2G
org.gradle.java.home=/root/.local/jdk
EOF
  mkdir -p /root/minecraft-dev/src/main/java/com/ace/example /root/minecraft-dev/src/main/resources /root/minecraft-dev/.vscode
  cat > /root/minecraft-dev/src/main/resources/fabric.mod.json <<'EOF'
{
  "schemaVersion": 1,
  "id": "examplemod",
  "version": "0.1.0",
  "name": "Example Mod",
  "environment": "*",
  "entrypoints": { "main": ["com.ace.example.ExampleMod"] },
  "depends": { "fabricloader": ">=0.16.0", "minecraft": "~1.21.1", "java": ">=21", "fabric-api": "*" }
}
EOF
  cat > /root/minecraft-dev/src/main/java/com/ace/example/ExampleMod.java <<'EOF'
package com.ace.example;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ExampleMod implements ModInitializer {
    public static final String MOD_ID = "examplemod";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        LOGGER.info("Example mod loaded");
    }
}
EOF
  cat > /root/minecraft-dev/.vscode/tasks.json <<'EOF'
{
  "version": "2.0.0",
  "tasks": [
    {
      "label": "gradle build (Minecraft mod)",
      "type": "shell",
      "command": "/root/.local/gradle/bin/gradle",
      "args": ["build"],
      "options": { "cwd": "/root/minecraft-dev" },
      "group": { "kind": "build", "isDefault": true },
      "problemMatcher": []
    },
    {
      "label": "gradle runClient",
      "type": "shell",
      "command": "/root/.local/gradle/bin/gradle",
      "args": ["runClient"],
      "options": { "cwd": "/root/minecraft-dev" },
      "problemMatcher": []
    }
  ]
}
EOF
  cat > /root/minecraft-dev/.vscode/settings.json <<'EOF'
{
  "java.configuration.runtimes": [
    { "name": "JavaSE-21", "path": "/root/.local/jdk", "default": true }
  ],
  "gradle.javaHome": "/root/.local/jdk"
}
EOF
  cat > /root/minecraft-dev/README.md <<'EOF'
# Minecraft dev setup

Fabric mod workspace. Open this folder in VS Code (File > Open Folder > /root/minecraft-dev) and run the task "gradle build (Minecraft mod)", or in a terminal:

    cd /root/minecraft-dev
    gradle build
    gradle runClient
EOF
  for RC in /root/.bashrc /root/.profile; do
    if ! grep -q "mint-local-bin" "$RC" 2>/dev/null; then
      {
        echo '# mint-local-bin'
        echo 'export PATH=/root/.local/bin:/root/.local/gradle/bin:/root/.local/jdk/bin:$PATH'
        echo 'export JAVA_HOME=/root/.local/jdk'
        echo 'export DISPLAY=:99'
      } >> "$RC"
    fi
  done
  date -u +%FT%TZ > /root/.mint/installed-v1
  echo "installed apps into the saved home"
fi
mkdir -p /root/.mint/wa-readonly
cp -r "$SCRIPT_DIR/wa-readonly/." /root/.mint/wa-readonly/ 2>/dev/null || true
echo "setup done"
