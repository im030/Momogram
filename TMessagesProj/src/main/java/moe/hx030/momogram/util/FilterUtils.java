// SPDX-License-Identifier: LicenseRef-AGPLNC-1.0
package moe.hx030.momogram.util;

import android.text.TextUtils;
import android.util.Log;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ChatActivity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.regex.Pattern;

import moe.hx030.momogram.MomoConfig;
import moe.hx030.momogram.cc.CCConverter;
import moe.hx030.momogram.cc.CCTarget;

public class FilterUtils {

    private final static ConcurrentHashMap<Long, Integer> pendingIds = new ConcurrentHashMap<>();

    public enum Result {
        Blocked,
        Passed,
        Pending
    }

    public static Result filterPM(int currentAccount, MessageObject messageObject, TLObject diff) {
        return filterPM(currentAccount, messageObject.getChatId(), messageObject.getSenderId(), messageObject.isFromUser(), diff);
    }

    public static Result filterPM(int currentAccount, Long chatId, Long senderId, Boolean isFromUser, TLObject diff) {
        if (senderId == null) return Result.Passed;
        if (chatId == null) chatId = 0L;
        if (isFromUser == null) isFromUser = true;

        ContactsController contactsController = ContactsController.getInstance(currentAccount);
        MessagesController messagesController = MessagesController.getInstance(currentAccount);
        MessagesStorage messagesStorage = MessagesStorage.getInstance(currentAccount);
        NotificationsController notificationsController = NotificationsController.getInstance(currentAccount);

        if (MomoConfig.ignoreBlocked.Bool() && messagesController.blockedPeers.indexOfKey(senderId) >= 0) {
            return Result.Blocked;
        }

        if (!MomoConfig.autoArchiveAndMute.Bool() || senderId <= 0 || chatId != 0 || !isFromUser) {
            return Result.Passed;
        }

        if (MomoConfig.debugAntiSpam.Bool())
            Log.d("030-debugspam", String.format("PM?, id=%d, chat=%d, isSvc=%s, isContact=%s",
                    senderId, chatId, UserObject.isService(senderId),
                    contactsController.isContact(senderId)));

        TLGen_User currentUser = messagesStorage.getUserSync(chatId);

        if (!UserObject.isService(senderId) && !contactsController.isContact(senderId)) {
            if (MessagesStorage.getInstance(currentAccount).isExistingChat(senderId)) return Result.Passed;

            if (currentUser == null) {
                ArrayList<TLGen_User> users = null;
                if (diff != null) {
                    try {
                        Object us = ReflectUtil.getFieldValue(diff, "users");
                        if (us instanceof ArrayList arr && !arr.isEmpty() && arr.get(0) instanceof TLGen_User)
                            users = (ArrayList<TLGen_User>) us;

                        for (TLGen_User u : users) {
                            if (u.id == senderId) {
                                currentUser = u;
                                break;
                            }
                        }
                    } catch (Exception ex) {
                        Log.e("030-filter", String.format("failed to get %d from current update data, skipping", senderId), ex);
                    }
                }
                // pending if not in the same slice of update diff
                if (currentUser == null) {
                    pendingIds.compute(senderId, (id, val) -> {
                        if (val == null) return 1;
                        return ++val;
                    });
                    return Result.Pending;
                }
            }

            if (currentUser.bot) return Result.Passed; // bots can't send first msg
            final ArrayList<Long> list = new ArrayList<>(1);
            list.add(senderId);
            if (MomoConfig.autoArchiveAndMuteNoCommonGroupOnly.Bool()) {
                messagesController.loadFullUser(currentUser, messagesStorage.classGuid, true, uf -> {
                    if (uf != null && uf.common_chats_count > 0) return;
                    Log.d("030-spam", "no common group => archive & mute " + senderId);
                    archiveAndMute(messagesController, notificationsController, list, senderId);
                });
            } else {
                Log.d("030-spam", "archive & mute " + senderId);
                archiveAndMute(messagesController, notificationsController, list, senderId);
            }
        } else if (currentUser == null) {
            Log.e("030-filter", String.format("cannot fetch currentUser for %d %d, skipping...", senderId, chatId));
            int attempts = pendingIds.compute(senderId, (id, val) -> {
                if (val == null) return 1;
                return ++val;
            });
            if (attempts > 3) pendingIds.remove(senderId);
            return Result.Pending;
        }

        return Result.Passed;
    }

    public static void checkPendingIds(int currentAccount) {
        if (pendingIds.isEmpty()) return;
        Log.d("030-filter", String.format("checkPendingIds: count=%d", pendingIds.size()));
        List<Long> pending = List.of(pendingIds.keySet().toArray(new Long[0]));
        pendingIds.clear();
        Utilities.stageQueue.postRunnable(() -> {
            for (Long id : pending) {
                if (filterPM(currentAccount, null, id, null, null) == Result.Pending) {
                    pendingIds.compute(id, (__, val) -> {
                        if (val == null) return 1;
                        return ++val;
                    });
                }
            }
        });
    }

    public static void archiveAndMute(MessagesController messagesController, NotificationsController notificationsController, ArrayList<Long> list, long id) {
        AndroidUtilities.runOnUIThread(() -> {
            messagesController.addDialogToFolder(list, 1, -1, null, 0);
            notificationsController.setDialogNotificationsSettings(id, 0, NotificationsController.SETTING_MUTE_FOREVER);
        });
    }

    private static Set<CCTarget> CCTargets;
    public static boolean checkName(Pattern regex, String firstname, String lastname, boolean useOpenCC) {
        if (regex == null) return false;
        if (regex.matcher(firstname).find()) return true;
        if (!TextUtils.isEmpty(lastname) && regex.matcher(lastname).find()) return true;
        if (useOpenCC) {
            if (CCTargets == null) CCTargets = Set.of(CCTarget.TC, CCTarget.SC);

            for (CCTarget target : CCTargets) {
                CCConverter conv = CCConverter.get(target);
                if (regex.matcher(conv.convert(firstname)).find()) return true;
                if (!TextUtils.isEmpty(lastname) && regex.matcher(conv.convert(lastname)).find()) return true;
            }
        }
        return false;
    }

    public static boolean checkString(Pattern regex, String str, boolean useOpenCC) {
        if (regex == null || TextUtils.isEmpty(str)) return false;
        if (regex.matcher(str).find()) return true;
        if (useOpenCC) {
            if (CCTargets == null) CCTargets = Set.of(CCTarget.TC, CCTarget.SC);

            for (CCTarget target : CCTargets) {
                CCConverter conv = CCConverter.get(target);
                if (regex.matcher(conv.convert(str)).find()) return true;
            }
        }
        return false;
    }

    private static String cachedFilterBypassCharsStr = null;
    private static HashSet<Integer> cachedFilterBypassCharSet = null;
    private static final LinkedHashSet<String> processedSpamKeys = new LinkedHashSet<>();

    private static HashSet<Integer> getFilterBypassCharSet() {
        String s = MomoConfig.filterBypassChars.String();
        if (cachedFilterBypassCharSet != null && Objects.equals(s, cachedFilterBypassCharsStr)) {
            return cachedFilterBypassCharSet;
        }
        cachedFilterBypassCharsStr = s;
        cachedFilterBypassCharSet = new HashSet<>();
        if (s != null) {
            for (int i = 0; i < s.length(); i++) {
                cachedFilterBypassCharSet.add((int) s.charAt(i));
            }
        }
        return cachedFilterBypassCharSet;
    }

    private static boolean exceedsRatio(HashSet<Integer> charSet, String str, int thresholdPercent) {
        if (charSet == null || charSet.isEmpty() || str == null || str.isEmpty()) return false;
        int count = 0;
        for (int i = 0; i < str.length(); i++) {
            if (charSet.contains((int) str.charAt(i))) count++;
        }
        return count * 100L >= (long) thresholdPercent * str.length();
    }

    // Strings too short for the threshold to require more than one bypass char are skipped
    // (a single bypass char would trip the ratio on every message). Max "short" length = 100 / threshold,
    // e.g. 30% -> <= 3 chars, 50% -> <= 2, 90% -> <= 1.
    private static boolean exceedsRatioField(HashSet<Integer> charSet, String str, int thresholdPercent) {
        if (str == null || str.isEmpty()) return false;
        if (thresholdPercent > 0 && str.length() <= 100 / thresholdPercent) return false;
        return exceedsRatio(charSet, str, thresholdPercent);
    }

    private static synchronized boolean markSpamHandled(long dialogId, int msgId) {
        String key = dialogId + ":" + msgId;
        if (!processedSpamKeys.add(key)) return false;
        if (processedSpamKeys.size() > 200) {
            Iterator<String> it = processedSpamKeys.iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            }
        }
        return true;
    }

    private static void actOnSpam(int currentAccount, MessageObject messageObject, TLGen_User user, long chatId, long dialogId) {
        int action = MomoConfig.filterBypassCharsAction.Int();
        TLGen_Chat chat = MessagesController.getInstance(currentAccount).getChat(chatId);
        boolean canDelete = chat != null && ChatObject.canUserDoAdminAction(chat, ChatObject.ACTION_DELETE_MESSAGES);
        boolean canBan = chat != null && ChatObject.canUserDoAdminAction(chat, ChatObject.ACTION_BLOCK_USERS);

        boolean doDelete = (action == 0 || action == 2) && canDelete;
        boolean doBan = (action == 1 || action == 2) && canBan;
        if (!doDelete && !doBan) return;

        // only mark when an action can fire, so a later permission change still gets retried
        if (!markSpamHandled(dialogId, messageObject.getId())) return;

        MessagesController messagesController = MessagesController.getInstance(currentAccount);

        if (doDelete) {
            ArrayList<Integer> ids = new ArrayList<>(1);
            ids.add(messageObject.getId());
            messagesController.deleteMessages(ids, null, null, dialogId, (int) messageObject.getTopicId(), true, ChatActivity.MODE_DEFAULT);
        }

        if (doBan) {
            messagesController.banUserFromChat(chatId, user, (response, error) -> {
                if (error != null) {
                    Log.e("030-filter", String.format("ban err %d: %s", error.code, error.text));
                }
            });
        }
    }

    public static void filterGroupChars(int currentAccount, MessageObject messageObject, TLGen_updates_Difference diff) {
        if (!MomoConfig.checkFilterBypassChars.Bool()) return;
        if (messageObject == null || messageObject.messageOwner == null) return;

        long dialogId = messageObject.getDialogId();
        if (!MomoConfig.filterBypassCharsGroupsData.contains(dialogId)) return;

        if (messageObject.isOutOwner()) return;
        if (messageObject.messageOwner.action != null) return;
        if (!(messageObject.messageOwner.from_id instanceof TLGen_Peer_peerUser)) return;

        long senderId = ((TLGen_Peer_peerUser) messageObject.messageOwner.from_id).user_id;
        if (senderId <= 0) return;

        MessagesController messagesController = MessagesController.getInstance(currentAccount);
        TLGen_User user = messagesController.getUser(senderId);
        if (user == null && diff != null && diff.users != null) {
            for (TLGen_User u : diff.users) {
                if (u != null && u.id == senderId) {
                    user = u;
                    break;
                }
            }
        }
        if (user == null) return;
        final TLGen_User senderUser = user;

        long chatId = messageObject.getChatId();
        if (messagesController.isAdmin(chatId, senderId)) return;
        if (ContactsController.getInstance(currentAccount).isContact(senderId)) return;

        HashSet<Integer> charSet = getFilterBypassCharSet();
        if (charSet == null || charSet.isEmpty()) return;
        int threshold = MomoConfig.filterBypassCharsRatio.Int();

        String text = messageObject.messageOwner.message;
        boolean syncSpam = exceedsRatioField(charSet, text, threshold)
                || exceedsRatioField(charSet, senderUser.first_name, threshold)
                || exceedsRatioField(charSet, senderUser.last_name, threshold);

        TLGen_UserFull uf = messagesController.getUserFull(senderId);
        if (uf != null) {
            if (syncSpam || exceedsRatioField(charSet, uf.about, threshold)) {
                actOnSpam(currentAccount, messageObject, senderUser, chatId, dialogId);
            }
        } else if (syncSpam) {
            actOnSpam(currentAccount, messageObject, senderUser, chatId, dialogId);
        } else {
            messagesController.loadFullUser(senderUser, 0, true, full -> {
                if (full != null && exceedsRatioField(charSet, full.about, threshold)) {
                    actOnSpam(currentAccount, messageObject, senderUser, chatId, dialogId);
                }
            });
        }
    }

}
