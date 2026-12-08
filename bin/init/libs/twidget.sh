#!/bin/bash

source "bin/init/env.sh"

git submodule update --init TMessagesProj/jni/twidget/nova-safe TMessagesProj/jni/twidget/twidget TMessagesProj/jni/twidget/widget-sandbox

./TMessagesProj/jni/prebuild/build_twidget_rust.sh
