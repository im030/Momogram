#!/bin/bash

source "bin/init/env.sh"

git submodule update --init TMessagesProj/jni/td

./TMessagesProj/jni/prebuild/build_tdlib.sh
