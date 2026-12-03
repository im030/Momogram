#!/bin/bash

source "bin/init/env.sh"

git submodule update --init TMessagesProj/jni/twidget/nova

./TMessagesProj/jni/prebuild/build_nova.sh
