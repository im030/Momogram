#!/bin/bash
# SPDX-License-Identifier: LicenseRef-AGPLNC-1.0

source "bin/init/env.sh"

git submodule update --init TMessagesProj/jni/td

./TMessagesProj/jni/prebuild/build_tdlib.sh
