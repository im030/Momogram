// SPDX-License-Identifier: LicenseRef-AGPLNC-1.0
package moe.hx030.momogram.util;

import android.util.LongSparseArray;

import org.telegram.messenger.FileLoader;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessageSuggestionParams;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.SendMessageChatArguments;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;

/**
 * Enhanced redirectors: rebuilds no-quote forwards client-side so URL redirects
 * reach the wire. Albums are rebuilt whole (shared groupId) with media carried
 * by copied file_reference (send_by_ref); unrebuildable messages are left in
 * the list for the normal forward path.
 */
public class ForwardRedirectHelper {

    private static final int GROUP_SIZE = 10;

    // Rebuilds matching messages; leaves the rest in `messages`. True if any was sent here.
    public static boolean trySend(int account, ArrayList<MessageObject> messages, long peer, boolean notify,
                                  int scheduleDate, MessageObject replyToTopMsg, long monoForumPeer,
                                  SendMessageChatArguments chatArguments, MessageSuggestionParams suggestionParams) {
        if (!UrlRedirector.enabled() || messages == null || messages.isEmpty()) {
            return false;
        }
        // Albums with 2+ members are rebuilt as one group (sendAlbum); others individually.
        LongSparseArray<ArrayList<MessageObject>> albumsByGroup = new LongSparseArray<>();
        for (int i = 0; i < messages.size(); i++) {
            MessageObject message = messages.get(i);
            long groupId = message != null ? message.getGroupId() : 0;
            if (groupId != 0) {
                ArrayList<MessageObject> album = albumsByGroup.get(groupId);
                if (album == null) {
                    album = new ArrayList<>();
                    albumsByGroup.put(groupId, album);
                }
                album.add(message);
            }
        }

        ArrayList<MessageObject> rest = new ArrayList<>();
        boolean anySent = false;
        LongSparseArray<Boolean> handledAlbums = new LongSparseArray<>();
        for (int i = 0; i < messages.size(); i++) {
            MessageObject message = messages.get(i);
            long groupId = message != null ? message.getGroupId() : 0;
            if (groupId != 0) {
                ArrayList<MessageObject> album = albumsByGroup.get(groupId);
                if (album.size() > 1) {
                    if (handledAlbums.get(groupId, false)) {
                        continue;
                    }
                    handledAlbums.put(groupId, true);
                    if (sendAlbum(account, new ArrayList<>(album), peer, notify, scheduleDate, replyToTopMsg,
                            monoForumPeer, chatArguments, suggestionParams)) {
                        anySent = true;
                    } else {
                        // Not rebuildable — normal forward keeps the album grouped.
                        rest.addAll(album);
                    }
                    continue;
                }
            }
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

    // Rebuilds an album as one group (shared groupId, "final" on the last) with
    // media referenced by copied file_reference. False when nothing matches or
    // any member can't be rebuilt — the caller then forwards it normally.
    private static boolean sendAlbum(int account, ArrayList<MessageObject> album, long peer, boolean notify,
                                     int scheduleDate, MessageObject replyToTopMsg, long monoForumPeer,
                                     SendMessageChatArguments chatArguments, MessageSuggestionParams suggestionParams) {
        if (album == null || album.size() < 2) {
            return false;
        }
        Collections.sort(album, (o1, o2) -> {
            if (o1.messageOwner == null || o2.messageOwner == null) {
                return 0;
            }
            int dateCompare = Integer.compare(o1.messageOwner.date, o2.messageOwner.date);
            return dateCompare != 0 ? dateCompare : Integer.compare(o1.messageOwner.id, o2.messageOwner.id);
        });
        boolean anyMatch = false;
        for (MessageObject message : album) {
            if (matchesRedirect(message)) {
                anyMatch = true;
                break;
            }
        }
        if (!anyMatch) {
            return false;
        }
        ArrayList<AlbumMember> members = new ArrayList<>(album.size());
        for (MessageObject message : album) {
            AlbumMember member = prepareMember(account, message);
            if (member == null) {
                return false;
            }
            members.add(member);
        }

        long groupId = 0;
        int count = members.size();
        for (int i = 0; i < count; i++) {
            AlbumMember member = members.get(i);
            SendMessagesHelper.SendMessageParams params;
            if (member.document != null) {
                params = SendMessagesHelper.SendMessageParams.of(member.document, null, member.path, peer, null,
                        replyToTopMsg, member.text, member.entities, null, null, notify, scheduleDate, 0, 0,
                        member.document, null, false, false);
            } else if (member.photo != null) {
                params = SendMessagesHelper.SendMessageParams.of(member.photo, member.path, peer, null, replyToTopMsg,
                        member.text, member.entities, null, null, notify, scheduleDate, 0, 0,
                        member.photo, false, member.hasMediaSpoilers);
            } else {
                params = SendMessagesHelper.SendMessageParams.of(member.text, peer, null, replyToTopMsg, null, true,
                        member.entities, null, null, notify, scheduleDate, 0, null, false);
            }
            params.monoForumPeer = monoForumPeer;
            params.suggestionParams = suggestionParams;
            params.sendMessageChatArguments = chatArguments;
            if (params.params == null) {
                params.params = new HashMap<>();
            }
            if (i % GROUP_SIZE == 0) {
                groupId = Utilities.random.nextLong();
            }
            params.params.put("groupId", "" + groupId);
            if (i % GROUP_SIZE == GROUP_SIZE - 1 || i == count - 1) {
                params.params.put("final", "1");
            }
            if (member.photo != null || member.document != null) {
                params.params.put("send_by_ref", "1");
            }
            SendMessagesHelper.getInstance(account).sendMessage(params);
        }
        return true;
    }

    private static boolean matchesRedirect(MessageObject message) {
        if (message == null || message.messageOwner == null) {
            return false;
        }
        String text = message.messageOwner.message;
        return text != null && !text.trim().isEmpty()
                && UrlRedirector.needsRedirect(text, message.messageOwner.entities, UrlRedirector.CONTEXT_FORWARD_NOQUOTE);
    }

    // Copies the member's media (with file_reference) and redirects its text.
    // Null when the media can't be rebuilt — the whole album then falls back.
    private static AlbumMember prepareMember(int account, MessageObject message) {
        if (message == null || message.messageOwner == null) {
            return null;
        }
        TLRPC.Message owner = message.messageOwner;
        AlbumMember member = new AlbumMember();

        String text = owner.message;
        if (text != null && !text.trim().isEmpty()) {
            member.text = text;
            if (owner.entities != null) {
                member.entities = copyEntities(owner.entities);
            }
            if (UrlRedirector.needsRedirect(text, member.entities, UrlRedirector.CONTEXT_FORWARD_NOQUOTE)) {
                String newText = UrlRedirector.redirectStandalone(text, member.entities, UrlRedirector.CONTEXT_FORWARD_NOQUOTE);
                if (newText != null) {
                    member.text = newText;
                }
            }
        }

        TLRPC.MessageMedia media = owner.media;
        if (media == null) {
            return member;
        }
        if (media instanceof TLRPC.TL_messageMediaPhoto) {
            TLRPC.TL_photo photo = copyPhoto(((TLRPC.TL_messageMediaPhoto) media).photo);
            if (photo == null) {
                return null;
            }
            member.photo = photo;
            member.path = photoPath(account, photo);
            member.hasMediaSpoilers = message.hasMediaSpoilers();
            return member;
        }
        if (media instanceof TLRPC.TL_messageMediaDocument) {
            TLRPC.TL_document document = copyDocument(((TLRPC.TL_messageMediaDocument) media).document);
            if (document == null) {
                return null;
            }
            member.document = document;
            member.path = documentPath(account, document);
            return member;
        }
        return null;
    }

    private static class AlbumMember {
        TLRPC.TL_photo photo;
        TLRPC.TL_document document;
        String path;
        String text;
        ArrayList<TLRPC.MessageEntity> entities;
        boolean hasMediaSpoilers;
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
            // No text — nothing to redirect.
            return false;
        }
        if (!UrlRedirector.needsRedirect(text, owner.entities, UrlRedirector.CONTEXT_FORWARD_NOQUOTE)) {
            return false;
        }

        ArrayList<TLRPC.MessageEntity> entities = copyEntities(owner.entities);
        String newText = UrlRedirector.redirectStandalone(text, entities, UrlRedirector.CONTEXT_FORWARD_NOQUOTE);
        if (newText == null) {
            // Only anchor targets were rewritten; keep the display text.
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