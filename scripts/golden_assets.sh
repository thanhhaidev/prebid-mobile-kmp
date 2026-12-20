#!/usr/bin/env bash
# Makes what benchmarks/golden/response_server.py serves besides the responses, in <dir>: a 4-second video
# (ad-video.mp4, ffmpeg) and a certificate for its https twin, the stand-in Prebid Cache (server.pem, server.key, for
# 127.0.0.1), signed by a throwaway root (ca.pem) that the golden apps trust. The root's key is deleted once it has
# signed, so it can't sign anything else.
#
# Usage: scripts/golden_assets.sh <dir>
set -euo pipefail

DIR=${1:?usage: $0 <dir>}
mkdir -p "$DIR"
cd "$DIR"

openssl req -x509 -newkey rsa:2048 -nodes -keyout ca.key -out ca.pem -days 30 -subj "/CN=Prebid KMP golden test root" \
  -addext "basicConstraints=critical,CA:TRUE" -addext "keyUsage=critical,keyCertSign,cRLSign" 2> /dev/null
openssl req -newkey rsa:2048 -nodes -keyout server.key -out server.csr -subj "/CN=127.0.0.1" 2> /dev/null
cat > server.ext <<EXT
basicConstraints=CA:FALSE
keyUsage=critical,digitalSignature,keyEncipherment
extendedKeyUsage=serverAuth
subjectAltName=IP:127.0.0.1,DNS:localhost
EXT
openssl x509 -req -in server.csr -CA ca.pem -CAkey ca.key -CAcreateserial -out server.pem -days 30 \
  -extfile server.ext 2> /dev/null
rm -f ca.key ca.srl server.csr server.ext

ffmpeg -loglevel error -y -f lavfi -i "testsrc=size=320x480:rate=25:duration=4" \
  -f lavfi -i "anullsrc=channel_layout=stereo:sample_rate=44100" -t 4 \
  -c:v libx264 -profile:v baseline -pix_fmt yuv420p -c:a aac -movflags +faststart -shortest ad-video.mp4
