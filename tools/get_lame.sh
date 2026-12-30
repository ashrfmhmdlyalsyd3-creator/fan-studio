set -e
cd app/src/main/cpp
curl -fsSL -o lame.tar.gz https://downloads.sourceforge.net/project/lame/lame/3.100/lame-3.100.tar.gz
echo "ddfe36cab873794038ae2c1210557ad34857a4b6bdc515785d1da9e175b1da1e  lame.tar.gz" | sha256sum -c
tar xzf lame.tar.gz && rm -rf lame && mv lame-3.100 lame && rm lame.tar.gz
