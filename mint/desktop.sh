#!/bin/bash
set -e
export DEBIAN_FRONTEND=noninteractive
export PATH=/root/.local/bin:/root/.local/gradle/bin:/root/.local/jdk/bin:$PATH
export JAVA_HOME=/root/.local/jdk
rm -f /tmp/desktop.env
apt-get update -qq >/dev/null 2>&1 || true
apt-get install -y -qq --no-install-recommends xvfb x11vnc novnc websockify xdotool openbox xterm libnss3 libgbm1 libasound2 libcups2 libgtk-3-0 libxss1 libxtst6 libatk-bridge2.0-0 libdrm2 libxkbcommon0 libxcomposite1 libxdamage1 libxrandr2 libpango-1.0-0 libcairo2 libxshmfence1 fonts-dejavu-core >/dev/null 2>&1 || true
if [ ! -x /root/.local/bin/cloudflared ]; then
  curl -fsSL "https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-amd64" -o /root/.local/bin/cloudflared
  chmod +x /root/.local/bin/cloudflared
fi
export DISPLAY=:99
pkill -x Xvfb 2>/dev/null || true
pkill -x x11vnc 2>/dev/null || true
pkill -x websockify 2>/dev/null || true
pkill -x cloudflared 2>/dev/null || true
pkill -f "key_serve[r].py" 2>/dev/null || true
sleep 1
Xvfb :99 -screen 0 1366x768x24 -nolisten tcp >/tmp/xvfb.log 2>&1 &
sleep 2
openbox >/tmp/openbox.log 2>&1 &
sleep 1
x11vnc -display :99 -forever -shared -nopw -localhost -rfbport 5900 >/tmp/x11vnc.log 2>&1 &
websockify --web /usr/share/novnc 6081 127.0.0.1:5900 >/tmp/websockify.log 2>&1 &
KEY_TOKEN=$(head -c 32 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 24)
export KEY_TOKEN
python3 "$(dirname "$0")/key_server.py" >/tmp/key_server.log 2>&1 &
sleep 2
cloudflared tunnel --url http://127.0.0.1:6081 --no-autoupdate >/tmp/tunnel_vnc.log 2>&1 &
cloudflared tunnel --url http://127.0.0.1:8090 --no-autoupdate >/tmp/tunnel_keys.log 2>&1 &
VNC_URL=""
KEYS_URL=""
for i in $(seq 1 40); do
  if [ -z "$VNC_URL" ]; then VNC_URL=$(grep -Eo 'https://[a-zA-Z0-9-]+\.trycloudflare\.com' /tmp/tunnel_vnc.log | head -1); fi
  if [ -z "$KEYS_URL" ]; then KEYS_URL=$(grep -Eo 'https://[a-zA-Z0-9-]+\.trycloudflare\.com' /tmp/tunnel_keys.log | head -1); fi
  [ -n "$VNC_URL" ] && [ -n "$KEYS_URL" ] && break
  sleep 2
done
cat > /tmp/desktop.env <<EOF
VNC_URL=$VNC_URL
KEYS_URL=$KEYS_URL
KEY_TOKEN=$KEY_TOKEN
EOF
if [ -x /root/.local/bin/wa-web ]; then
  /root/.local/bin/wa-web >/dev/null 2>&1 &
fi
echo "desktop ready"
