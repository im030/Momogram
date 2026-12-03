#!/bin/bash

source "bin/init/env.sh"

git submodule update --init TMessagesProj/jni/third_party/boringssl

./TMessagesProj/jni/prebuild/build_boringssl.sh
