public boolean verifiedExtended() {
    return verified || moe.hx030.momogram.util.ArrayUtil.contains(moe.hx030.momogram.NekoXConfig.officialChats, (Long) id);
}

@androidx.annotation.NonNull
@Override
public String toString() {
    return String.format("%s(%s - %d - %d)", title, username, id, hashCode());
}