package org.telegram.messenger;

import android.text.TextUtils;
import android.util.LongSparseArray;
import android.util.SparseArray;

import androidx.annotation.Nullable;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.RequestDelegate;
import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import moe.hx030.momogram.util.ModUtil;
import moe.hx030.momogram.MomoConfig;

public class MemberRequestsController extends BaseController {

    public static final int LIMIT = 30;

    private static final SparseArray<MemberRequestsController> instances = new SparseArray<>();

    public static MemberRequestsController getInstance(int accountNum) {
        MemberRequestsController local = instances.get(accountNum);
        if (local == null) {
            synchronized (MemberRequestsController.class) {
                local = instances.get(accountNum);
                if (local == null) {
                    local = new MemberRequestsController(accountNum);
                    instances.put(accountNum, local);
                }
            }
        }
        return local;
    }

    private final LongSparseArray<TLGen_messages_ChatInviteImporters> firstImportersCache = new LongSparseArray<>();

    public MemberRequestsController(int accountNum) {
        super(accountNum);
    }

    @Nullable
    public TLGen_messages_ChatInviteImporters getCachedImporters(long chatId) {
        return ModUtil.filterJoinRequests(currentAccount, chatId, firstImportersCache.get(chatId));
    }

    public int getImporters(final long chatId, final String query, TLGen_ChatInviteImporter lastImporter, LongSparseArray<TLGen_User> users, RequestDelegate onComplete) {
        return getImporters(chatId, query, lastImporter, users, onComplete, true);
    }

    public int getImporters(final long chatId, final String query, TLGen_ChatInviteImporter lastImporter, LongSparseArray<TLGen_User> users, RequestDelegate onComplete, boolean filter) {
        boolean isEmptyQuery = TextUtils.isEmpty(query);
        TLMethod_messages_getChatInviteImporters req = new TLMethod_messages_getChatInviteImporters();
        req.peer = MessagesController.getInstance(currentAccount).getInputPeer(-chatId);
        req.requested = true;
        req.limit = LIMIT;
        if (!isEmptyQuery) {
            req.q = query;
        }
        if (lastImporter == null) {
            req.offset_user = new TLGen_InputUser_inputUserEmpty();
        } else {
            req.offset_user = getMessagesController().getInputUser(users.get(lastImporter.user_id));
            req.offset_date = lastImporter.date;
        }
        return getConnectionsManager().sendRequest(req, (response, error) -> {
            AndroidUtilities.runOnUIThread(() -> {
                if (error == null) {
                    TLGen_messages_ChatInviteImporters importers =
                        filter ? ModUtil.filterJoinRequests(currentAccount, chatId, (TLGen_messages_ChatInviteImporters) response)
                            : (TLGen_messages_ChatInviteImporters) response;

                    if (lastImporter == null && isEmptyQuery)
                        firstImportersCache.put(chatId, importers);

                    onComplete.run(importers, error);
                    return;
                }
                onComplete.run(response, error);
            });
        });
    }

    public void onPendingRequestsUpdated(TLGen_Update_updatePendingJoinRequests update) {
        long peerId = MessageObject.getPeerId(update.peer);
        firstImportersCache.put(-peerId, null);
        TLGen_ChatFull chatFull = getMessagesController().getChatFull(-peerId);
        if (chatFull != null) {
            chatFull.requests_pending = update.requests_pending;
            chatFull.recent_requesters = update.recent_requesters;
            chatFull.flags |= 131072;
            getMessagesStorage().updateChatInfo(chatFull, false);
            getNotificationCenter().postNotificationName(NotificationCenter.chatInfoDidLoad, chatFull, 0, false, false);
        }
    }
}
