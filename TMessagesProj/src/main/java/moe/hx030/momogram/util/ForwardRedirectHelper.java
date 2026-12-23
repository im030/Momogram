// SPDX-License-Identifier: LicenseRef-AGPLNC-1.0
package moe.hx030.momogram.util;

import org.telegram.messenger.FileLoader;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessageSuggestionParams;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.SendMessageChatArguments;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.ArrayList;

/**
 * Enhanced redirectors: no-quote forward support. The standard forward
 * (messages.forwardMessages) is ID-based — the server sends its stored content,
 * so client-side text edits never reach the wire. When a matching redirector
 * rule exists, this helper rebuilds the send client-side (same approach as
 * translate-on-forward) applying the URL redirect to the message text or the
 * media caption. Messages that can't be rebuilt are left in the list so the
 * caller can still forward them through the normal path.
 */
public class ForwardRedirectHelper {

    // Sends every rebuildable message and leaves the rest in `messages`.
    // Returns true only when at least one message was sent through this path.
    public static boolean trySend(int account, ArrayList<MessageObject> messages, long peer, boolean notify,
                                  int scheduleDate, MessageObject replyToTopMsg, long monoForumPeer,
                                  SendMessageChatArguments chatArguments, MessageSuggestionParams suggestionParams) {
        if (!UrlRedirector.enabled() || messages == null || messages.isEmpty()) {
            return false;
        }
        ArrayList<MessageObject> rest = new ArrayList<>();
        boolean anySent = false;
        for (MessageObject message : messages) {
            if (sendSingle(account, message, peer, notify, scheduleDate, replyToTopMsg, monoForumPeer,
                    chatArguments, suggestionParams)) {
                anySent = true;
            } else {
                rest.add(message);
            }
        }
        if (!anySent) {
            return false;
        }
        messages.clear();
        messages.addAll(rest);
        return true;
    }

    private static boolean sendSingle(int account, MessageObject message, long peer, boolean notify, int scheduleDate,
                                      MessageObject replyToTopMsg, long monoForumPeer,
                                      SendMessageChatArguments chatArguments, MessageSuggestionParams suggestionParams) {
        if (message == null || message.messageOwner == null) {
            return false;
        }
        TLRPC.Message owner = message.messageOwner;
        TLRPC.MessageMedia media = owner.media;
        boolean isMedia = media != null && !(media instanceof TLRPC.TL_messageMediaWebPage);

        String text = owner.message;
        if (text == null || text.trim().isEmpty()) {
            // no text; a media without caption has nothing to redirect (see translate-on-forward)
            return false;
        }
        if (!UrlRedirector.needsRedirect(text, owner.entities, UrlRedirector.CONTEXT_FORWARD_NOQUOTE)) {
            return false;
        }

        ArrayList<TLRPC.MessageEntity> entities = copyEntities(owner.entities);
        String newText = UrlRedirector.redirectStandalone(text, entities, UrlRedirector.CONTEXT_FORWARD_NOQUOTE);
        if (newText == null) {
            // only anchor (text-url) targets were rewritten; the display text stays as-is
            newText = text;
        }

        if (isMedia) {
            if (media instanceof TLRPC.TL_messageMediaPhoto) {
                TLRPC.TL_photo photo = copyPhoto(((TLRPC.TL_messageMediaPhoto) media).photo);
                if (photo == null) {
                    return false;
                }
                SendMessagesHelper.SendMessageParams params = SendMessagesHelper.SendMessageParams.of(
                        photo, photoPath(account, photo), peer, null, replyToTopMsg, newText, entities,
                        null, null, notify, scheduleDate, 0, 0, photo, false, message.hasMediaSpoilers());
                params.monoForumPeer = monoForumPeer;
                params.suggestionParams = suggestionParams;
                params.sendMessageChatArguments = chatArguments;
                SendMessagesHelper.getInstance(account).sendMessage(params);
                return true;
            }
            if (media instanceof TLRPC.TL_messageMediaDocument) {
                TLRPC.TL_document document = copyDocument(((TLRPC.TL_messageMediaDocument) media).document);
                if (document == null) {
                    return false;
                }
                SendMessagesHelper.SendMessageParams params = SendMessagesHelper.SendMessageParams.of(
                        document, null, documentPath(account, document), peer, null, replyToTopMsg, newText, entities,
                        null, null, notify, scheduleDate, 0, 0, document, null, false, false);
                params.monoForumPeer = monoForumPeer;
                params.suggestionParams = suggestionParams;
                params.sendMessageChatArguments = chatArguments;
                SendMessagesHelper.getInstance(account).sendMessage(params);
                return true;
            }
            return false;
        }

        SendMessagesHelper.SendMessageParams params = SendMessagesHelper.SendMessageParams.of(
                newText, peer, null, replyToTopMsg, null, true, entities,
                null, null, notify, scheduleDate, 0, null, false);
        params.monoForumPeer = monoForumPeer;
        params.suggestionParams = suggestionParams;
        params.sendMessageChatArguments = chatArguments;
        SendMessagesHelper.getInstance(account).sendMessage(params);
        return true;
    }

    private static ArrayList<TLRPC.MessageEntity> copyEntities(ArrayList<TLRPC.MessageEntity> source) {
        ArrayList<TLRPC.MessageEntity> result = new ArrayList<>();
        if (source == null) {
            return result;
        }
        for (TLRPC.MessageEntity entity : source) {
            if (entity == null) {
                continue;
            }
            TLRPC.MessageEntity copy = TLObject.deepCopy(entity, TLRPC.MessageEntity::TLdeserialize);
            if (copy != null) {
                result.add(copy);
            }
        }
        return result;
    }

    private static TLRPC.TL_photo copyPhoto(TLRPC.Photo photo) {
        if (!(photo instanceof TLRPC.TL_photo)) {
            return null;
        }
        TLRPC.Photo copied = TLObject.deepCopy((TLRPC.TL_photo) photo, TLRPC.Photo::TLdeserialize);
        if (!(copied instanceof TLRPC.TL_photo)) {
            return null;
        }
        TLRPC.TL_photo copy = (TLRPC.TL_photo) copied;
        copy.file_reference = photo.file_reference != null ? photo.file_reference.clone() : new byte[0];
        return copy;
    }

    private static TLRPC.TL_document copyDocument(TLRPC.Document document) {
        if (!(document instanceof TLRPC.TL_document)) {
            return null;
        }
        TLRPC.Document copied = TLObject.deepCopy((TLRPC.TL_document) document, TLRPC.Document::TLdeserialize);
        if (!(copied instanceof TLRPC.TL_document)) {
            return null;
        }
        TLRPC.TL_document copy = (TLRPC.TL_document) copied;
        copy.file_reference = document.file_reference != null ? document.file_reference.clone() : new byte[0];
        return copy;
    }

    private static String photoPath(int account, TLRPC.TL_photo photo) {
        if (photo.sizes != null && !photo.sizes.isEmpty()) {
            TLRPC.PhotoSize size = photo.sizes.get(photo.sizes.size() - 1);
            if (size != null && size.location != null) {
                File path = FileLoader.getInstance(account).getPathToAttach(size.location, true);
                if (path != null) {
                    return path.toString();
                }
            }
        }
        return null;
    }

    private static String documentPath(int account, TLRPC.TL_document document) {
        File path = FileLoader.getInstance(account).getPathToAttach(document, true);
        return path != null ? path.toString() : null;
    }
}