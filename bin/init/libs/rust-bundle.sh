#!/bin/bash

source "bin/init/env.sh"

git submodule update --init TMessagesProj/jni/tlottie TMessagesProj/jni/tinyasr TMessagesProj/jni/third_party/libprisma TMessagesProj/jni/wallet-engine TMessagesProj/jni/mtproto-engine TMessagesProj/jni/twidget/nova-safe TMessagesProj/jni/twidget/twidget TMessagesProj/jni/twidget/widget-sandbox

./TMessagesProj/jni/prebuild/build_rust_bundle.sh
