#!/bin/bash
# SPDX-License-Identifier: LicenseRef-AGPLNC-1.0

source "bin/init/env.sh"

git submodule update --init TMessagesProj/jni/third_party/sqlite

./TMessagesProj/jni/prebuild/build_sqlite.sh
