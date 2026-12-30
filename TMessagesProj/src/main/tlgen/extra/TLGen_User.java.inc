public boolean verifiedExtended() {
    return verified || moe.hx030.momogram.util.ArrayUtil.contains(moe.hx030.momogram.NekoXConfig.developers, id);
}

@androidx.annotation.NonNull
@Override
public String toString() {
    return String.format("%s(%s - %d - %d)", first_name, username, id, hashCode());
}