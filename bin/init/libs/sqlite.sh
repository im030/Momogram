#!/bin/bash

source "bin/init/env.sh"

git submodule update --init TMessagesProj/jni/third_party/sqlite

./TMessagesProj/jni/prebuild/build_sqlite.sh
