#!/bin/bash

set -e

source "bin/init/env.sh"

bin/init/libs/boringssl.sh
bin/init/libs/h264.sh
bin/init/libs/opus.sh
bin/init/libs/libvpx.sh
bin/init/libs/ffmpeg.sh
bin/init/libs/rust-bundle.sh
bin/init/libs/wallet-engine.sh
bin/init/libs/tdlib.sh
bin/init/libs/sqlite.sh
bin/init/libs/twidget.sh
