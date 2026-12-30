// SPDX-License-Identifier: LicenseRef-AGPLNC-1.0
package moe.hx030.momogram.util;

import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.tgnet.tl.TL_iv;
import org.telegram.tgnet.tl.TL_keyboard;
import org.telegram.ui.iv.RichTextStyle;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.FormBody;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import moe.hx030.momogram.MomoConfig;

/**
 * Mirrors the currently-open Instant View article to a new telegra.ph page
 * using the public Telegraph API (https://api.telegra.ph).
 *
 * The public API has no uploadFile method and Telegram media is served over
 * MTProto (not a plain HTTP URL), so media can only be embedded by reference.
 * This mirrors the article's structure faithfully and embeds a photo by URL
 * when one is present; otherwise the caption is kept.
 */
public class TelegraphUtil {

    private static final String API_BASE = "https://api.telegra.ph";
    private static final String UPLOAD_URL = "https://telegra.ph/upload";
    private static final String CATBOX_URL = "https://catbox.moe/user/api.php";
    // Catbox limits per its docs (https://catbox.moe, https://catbox.moe/faq.php):
    // anonymous uploads are allowed up to 200 MB, and GIFs larger than 20 MB are rejected.
    private static final long CATBOX_MAX_FILE_SIZE = 200L * 1024 * 1024;
    private static final long CATBOX_MAX_GIF_SIZE = 20L * 1024 * 1024;
    private static final String PREF_TOKEN = "telegraph_access_token";
    private static final OkHttpClient CLIENT = new OkHttpClient();

    public interface Result {
        void onResult(String url, String error);
    }

    /** Reports mirror progress: one upload step per attachment, then the final create step. */
    public interface Progress {
        void onStep(int step, int total, String label);
    }

    /** Mirror the current instant view page (webPage.cached_page) to telegra.ph. */
    public static void mirrorPage(TLGen_WebPage webPage, int account, Progress progress, Result result) {
        if (webPage == null || webPage.cached_page == null ||
                webPage.cached_page.blocks == null || webPage.cached_page.blocks.isEmpty()) {
            if (result != null) result.onResult(null, "empty");
            return;
        }
        final String title = resolveTitle(webPage);
        final TLGen_Page page = webPage.cached_page;
        new Thread(() -> {
            try {
                Log.d("030-telegraph", "mirror: start");
                FileLoader fileLoader = FileLoader.getInstance(account);
                LinkedHashMap<String, ArrayList<TLObject>> media = new LinkedHashMap<>();
                collectMedia(page.blocks, webPage, media);
                final int total = media.size() + 1;
                HashMap<String, String> mediaMap = new HashMap<>();
                int step = 0;
                for (Map.Entry<String, ArrayList<TLObject>> entry : media.entrySet()) {
                    step++;
                    if (progress != null) progress.onStep(step, total, mediaLabel(entry.getKey()));
                    File file = findCachedFile(fileLoader, entry.getValue());
                    if (file == null) {
                        Log.d("030-telegraph", "no local file for " + entry.getKey());
                        continue;
                    }
                    String uploaded = uploadMedia(file);
                    Log.d("030-telegraph", "uploaded " + entry.getKey() + " -> " + uploaded);
                    if (uploaded != null) mediaMap.put(entry.getKey(), uploaded);
                }
                step++;
                if (progress != null) progress.onStep(step, total, LocaleController.getString(R.string.TelegraphStepCreating));
                Log.d("030-telegraph", "media resolved, count=" + mediaMap.size());
                final String content = toTelegraphContent(page.blocks, mediaMap);
                Log.d("030-telegraph", "content ready, length=" + content.length());
                if (TextUtils.isEmpty(content) || "[]".equals(content)) {
                    if (result != null) result.onResult(null, "empty");
                    return;
                }
                ensureToken(account, token -> {
                    if (TextUtils.isEmpty(token)) {
                        Log.d("030-telegraph", "result error=no_token");
                        if (result != null) result.onResult(null, "no_token");
                        return;
                    }
                    createPage(token, account, title, content, (url, error) -> {
                        if (!TextUtils.isEmpty(url)) {
                            Log.d("030-telegraph", "result url=" + url);
                            if (result != null) result.onResult(url, null);
                            return;
                        }
                        if (!isAuthError(error)) {
                            Log.d("030-telegraph", "result error=" + error);
                            if (result != null) result.onResult(null, TextUtils.isEmpty(error) ? "create_failed" : error);
                            return;
                        }
                        // access token revoked/expired -> refresh it and retry once
                        refreshToken(account, token2 -> {
                            if (TextUtils.isEmpty(token2)) {
                                Log.d("030-telegraph", "result error=no_token");
                                if (result != null) result.onResult(null, "no_token");
                                return;
                            }
                            createPage(token2, account, title, content, (url2, error2) -> {
                                if (result != null) {
                                    if (!TextUtils.isEmpty(url2)) {
                                        Log.d("030-telegraph", "result url=" + url2);
                                        result.onResult(url2, null);
                                    } else {
                                        Log.d("030-telegraph", "result error=" + error2);
                                        result.onResult(null, TextUtils.isEmpty(error2) ? "create_failed" : error2);
                                    }
                                }
                            });
                        });
                    });
                });
            } catch (Exception e) {
                Log.e("030-telegraph", "mirror error", e);
                if (result != null) result.onResult(null, "error");
            }
        }).start();
    }

    private static String resolveTitle(TLGen_WebPage webPage) {
        if (!TextUtils.isEmpty(webPage.title)) return webPage.title;
        if (!TextUtils.isEmpty(webPage.display_url)) return webPage.display_url;
        if (!TextUtils.isEmpty(webPage.url)) return webPage.url;
        return "Article";
    }

    // ---- Media resolution (local cache -> telegra.ph upload) ----

    private static String mediaLabel(String key) {
        return key != null && key.startsWith("photo:")
                ? LocaleController.getString(R.string.TelegraphStepUploadingPhoto)
                : LocaleController.getString(R.string.TelegraphStepUploadingFile);
    }

    public static int countUncachedMedia(TLGen_WebPage webPage, int account) {
        if (webPage == null || webPage.cached_page == null || webPage.cached_page.blocks == null) return 0;
        FileLoader fileLoader = FileLoader.getInstance(account);
        LinkedHashMap<String, ArrayList<TLObject>> media = new LinkedHashMap<>();
        collectMedia(webPage.cached_page.blocks, webPage, media);
        int uncached = 0;
        for (Map.Entry<String, ArrayList<TLObject>> entry : media.entrySet()) {
            if (findCachedFile(fileLoader, entry.getValue()) == null) {
                uncached++;
                Log.d("030-telegraph", "uncached media " + entry.getKey() + ", candidates=" + entry.getValue().size());
            }
        }
        return uncached;
    }

    private static void collectMedia(ArrayList<TL_iv.PageBlock> blocks, TLGen_WebPage webPage,
                                     LinkedHashMap<String, ArrayList<TLObject>> media) {
        if (blocks == null) return;
        for (TL_iv.PageBlock block : blocks) {
            if (block == null) continue;
            if (block instanceof TL_iv.pageBlockPhoto) {
                addPhotoCandidates(((TL_iv.pageBlockPhoto) block).photo_id, webPage, media);
            } else if (block instanceof TL_iv.pageBlockVideo) {
                addDocumentCandidate(((TL_iv.pageBlockVideo) block).video_id, webPage, media);
            } else if (block instanceof TL_iv.pageBlockAudio) {
                addDocumentCandidate(((TL_iv.pageBlockAudio) block).audio_id, webPage, media);
            } else if (block instanceof TL_iv.pageBlockDocument) {
                addDocumentCandidate(((TL_iv.pageBlockDocument) block).document_id, webPage, media);
            } else if (block instanceof TL_iv.pageBlockGroup) {
                collectMedia(((TL_iv.pageBlockGroup) block).blocks, webPage, media);
            } else if (block instanceof TL_iv.pageBlockCover) {
                TL_iv.PageBlock cover = ((TL_iv.pageBlockCover) block).cover;
                if (cover != null) {
                    ArrayList<TL_iv.PageBlock> single = new ArrayList<>();
                    single.add(cover);
                    collectMedia(single, webPage, media);
                }
            } else if (block instanceof TL_iv.pageBlockDetails) {
                collectMedia(((TL_iv.pageBlockDetails) block).blocks, webPage, media);
            } else if (block instanceof TL_iv.pageBlockEmbedPost) {
                collectMedia(((TL_iv.pageBlockEmbedPost) block).blocks, webPage, media);
            } else if (block instanceof TL_iv.pageBlockBlockquoteBlocks) {
                collectMedia(((TL_iv.pageBlockBlockquoteBlocks) block).blocks, webPage, media);
            }
        }
    }

    private static void addDocumentCandidate(long id, TLGen_WebPage webPage,
                                             LinkedHashMap<String, ArrayList<TLObject>> media) {
        String key = "doc:" + id;
        if (media.containsKey(key)) return;
        TLGen_Page page = webPage.cached_page;
        if (page == null || page.documents == null) return;
        for (TLRPC.Document document : page.documents) {
            if (document != null && document.id == id) {
                ArrayList<TLObject> candidates = new ArrayList<>();
                candidates.add(document);
                media.put(key, candidates);
                return;
            }
        }
    }

    private static void addPhotoCandidates(long id, TLGen_WebPage webPage,
                                           LinkedHashMap<String, ArrayList<TLObject>> media) {
        String key = "photo:" + id;
        if (media.containsKey(key)) return;
        // same lookup as WebPageUtils/ArticleViewer.getPhotoWithId: webPage.photo is checked first
        TLRPC.Photo photo = null;
        if (webPage.photo != null && webPage.photo.id == id) {
            photo = webPage.photo;
        } else {
            TLGen_Page page = webPage.cached_page;
            if (page != null && page.photos != null) {
                for (TLRPC.Photo candidate : page.photos) {
                    if (candidate != null && candidate.id == id) {
                        photo = candidate;
                        break;
                    }
                }
            }
        }
        if (photo == null || photo.sizes == null || photo.sizes.isEmpty()) return;

        ArrayList<TLObject> candidates = new ArrayList<>();
        // try the size the instant view cell actually requests first
        TLRPC.PhotoSize uiSize = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, AndroidUtilities.getPhotoSize());
        if (isValidPhotoSize(uiSize)) candidates.add(uiSize);
        // then every other usable size, largest first
        ArrayList<TLRPC.PhotoSize> sizes = new ArrayList<>();
        for (TLRPC.PhotoSize size : photo.sizes) {
            if (isValidPhotoSize(size)) sizes.add(size);
        }
        sizes.sort((a, b) -> Long.compare((long) b.w * b.h, (long) a.w * a.h));
        for (TLRPC.PhotoSize size : sizes) {
            if (!candidates.contains(size)) candidates.add(size);
        }
        if (!candidates.isEmpty()) media.put(key, candidates);
    }

    private static boolean isValidPhotoSize(TLRPC.PhotoSize size) {
        return size != null && size.location != null && !(size.location instanceof TLRPC.TL_fileLocationUnavailable);
    }

    /**
     * Mirrors the check the UI performs (getPathToAttach with and without the cache dir,
     * resolved through FilePathDatabase, then matched against every media dir by name),
     * instead of only probing the default file name in a fixed set of directories.
     */
    private static File findCachedFile(FileLoader fileLoader, ArrayList<TLObject> candidates) {
        if (candidates == null) return null;
        for (TLObject attach : candidates) {
            if (attach == null) continue;
            File file = FileLoader.getExistingFile(fileLoader.getPathToAttach(attach, true));
            if (file != null && file.exists()) return file;
            file = FileLoader.getExistingFile(fileLoader.getPathToAttach(attach, false));
            if (file != null && file.exists()) return file;
        }
        return null;
    }

    /**
     * Telegraph's own /upload currently answers HTTP 400 for every request, so catbox.moe
     * is used as the primary host; telegra.ph/upload is kept as a fallback.
     * Catbox rejects files above its size limit, so those go straight to telegra.ph.
     */
    private static String uploadMedia(File file) {
        long size = file.length();
        boolean gif = file.getName() != null && file.getName().toLowerCase().endsWith(".gif");
        if (size > CATBOX_MAX_FILE_SIZE || (gif && size > CATBOX_MAX_GIF_SIZE)) {
            Log.d("030-telegraph", "skip catbox, over its size limit: " + file.getName() + " size=" + size + " gif=" + gif);
            return uploadToTelegraph(file);
        }
        String url = uploadToCatbox(file);
        if (url == null) url = uploadToTelegraph(file);
        return url;
    }

    private static String uploadToCatbox(File file) {
        try {
            RequestBody body = RequestBody.create(file, MediaType.get("application/octet-stream"));
            MultipartBody multipart = new MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("reqtype", "fileupload")
                    .addFormDataPart("fileToUpload", file.getName(), body)
                    .build();
            Request request = new Request.Builder().url(CATBOX_URL).post(multipart).build();
            Response response = CLIENT.newCall(request).execute();
            String text = response.body() != null ? response.body().string().trim() : "";
            if (text.startsWith("http")) return text;
            Log.d("030-telegraph", "catbox response: " + text);
        } catch (Exception e) {
            Log.e("030-telegraph", "catbox upload error", e);
        }
        return null;
    }

    private static String uploadToTelegraph(File file) {
        try {
            RequestBody body = RequestBody.create(file, MediaType.get("application/octet-stream"));
            MultipartBody multipart = new MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("file", file.getName(), body)
                    .build();
            Request request = new Request.Builder().url(UPLOAD_URL).post(multipart).build();
            Response response = CLIENT.newCall(request).execute();
            String bodyStr = response.body() != null ? response.body().string() : "";
            String src = null;
            try {
                JSONArray array = new JSONArray(bodyStr);
                if (array.length() > 0) src = array.getJSONObject(0).optString("src", null);
            } catch (JSONException e) {
                src = new JSONObject(bodyStr).optString("src", null);
            }
            if (!TextUtils.isEmpty(src)) {
                return src.startsWith("http") ? src : "https://telegra.ph" + src;
            }
        } catch (Exception e) {
            Log.e("030-telegraph", "upload error", e);
        }
        return null;
    }

    // ---- Telegraph content conversion (TL_iv blocks -> telegra.ph DOM nodes) ----

    private static String toTelegraphContent(java.util.ArrayList<TL_iv.PageBlock> blocks, HashMap<String, String> mediaMap) {
        JSONArray out = new JSONArray();
        try {
            for (TL_iv.PageBlock block : blocks) {
                JSONObject node = renderBlock(block, mediaMap);
                if (node != null) out.put(node);
            }
        } catch (JSONException e) {
            Log.e("030-telegraph", "content error", e);
        }
        return out.toString();
    }

    private static JSONObject renderBlock(TL_iv.PageBlock block, HashMap<String, String> mediaMap) throws JSONException {
        if (block == null) return null;

        if (block instanceof TL_iv.pageBlockTitle
                || block instanceof TL_iv.pageBlockSubtitle
                || block instanceof TL_iv.pageBlockHeader
                || block instanceof TL_iv.pageBlockSubheader
                || block instanceof TL_iv.pageBlockHeading1
                || block instanceof TL_iv.pageBlockHeading2
                || block instanceof TL_iv.pageBlockHeading3
                || block instanceof TL_iv.pageBlockHeading4
                || block instanceof TL_iv.pageBlockHeading5
                || block instanceof TL_iv.pageBlockHeading6) {
            JSONArray children = inlineToNodes(block.text);
            if (children.length() == 0) return null;
            return element(headingTag(block), null, children);
        }

        if (block instanceof TL_iv.pageBlockParagraph
                || block instanceof TL_iv.pageBlockKicker
                || block instanceof TL_iv.pageBlockFooter
                || block instanceof TL_iv.pageBlockThinking) {
            JSONArray children = inlineToNodes(block.text);
            if (children.length() == 0) return null;
            return element("p", null, children);
        }

        if (block instanceof TL_iv.pageBlockPreformatted) {
            TL_iv.pageBlockPreformatted pre = (TL_iv.pageBlockPreformatted) block;
            String text = RichTextStyle.plainOf(pre.text);
            if (TextUtils.isEmpty(text)) return null;
            return element("pre", null, new JSONArray(text));
        }

        if (block instanceof TL_iv.pageBlockBlockquote) {
            TL_iv.pageBlockBlockquote quote = (TL_iv.pageBlockBlockquote) block;
            JSONArray children = inlineToNodes(quote.text);
            appendCaption(children, quote.caption);
            if (children.length() == 0) return null;
            return element("blockquote", null, children);
        }
        if (block instanceof TL_iv.pageBlockPullquote) {
            TL_iv.pageBlockPullquote quote = (TL_iv.pageBlockPullquote) block;
            JSONArray children = inlineToNodes(quote.text);
            appendCaption(children, quote.caption);
            if (children.length() == 0) return null;
            return element("blockquote", null, children);
        }
        if (block instanceof TL_iv.pageBlockBlockquoteBlocks) {
            TL_iv.pageBlockBlockquoteBlocks quote = (TL_iv.pageBlockBlockquoteBlocks) block;
            JSONArray children = blocksToNodes(quote.blocks, mediaMap);
            appendCaption(children, quote.caption);
            if (children.length() == 0) return null;
            return element("blockquote", null, children);
        }

        if (block instanceof TL_iv.pageBlockList) {
            JSONArray items = listItems(((TL_iv.pageBlockList) block).items, mediaMap);
            if (items.length() == 0) return null;
            return element("ul", null, items);
        }
        if (block instanceof TL_iv.pageBlockOrderedList) {
            JSONArray items = orderedListItems((TL_iv.pageBlockOrderedList) block, mediaMap);
            if (items.length() == 0) return null;
            return element("ol", null, items);
        }

        if (block instanceof TL_iv.pageBlockDivider) {
            return element("hr", null, null);
        }

        if (block instanceof TL_iv.pageBlockPhoto) {
            TL_iv.pageBlockPhoto photo = (TL_iv.pageBlockPhoto) block;
            JSONArray children = new JSONArray();
            // pageBlockPhoto.url is the tap-through link, not an image URL, so it is not a valid img src
            String src = mediaMap != null ? mediaMap.get("photo:" + photo.photo_id) : null;
            if (!TextUtils.isEmpty(src)) {
                JSONObject attrs = new JSONObject();
                try { attrs.put("src", src); } catch (JSONException ignored) {}
                children.put(element("img", attrs, null));
            }
            appendCaption(children, photo.caption);
            if (children.length() == 0) return null;
            return element("figure", null, children);
        }
        if (block instanceof TL_iv.pageBlockVideo) {
            TL_iv.pageBlockVideo video = (TL_iv.pageBlockVideo) block;
            JSONArray children = new JSONArray();
            String mediaUrl = mediaMap != null ? mediaMap.get("doc:" + video.video_id) : null;
            if (!TextUtils.isEmpty(mediaUrl)) {
                JSONObject attrs = new JSONObject();
                try { attrs.put("src", mediaUrl); } catch (JSONException ignored) {}
                children.put(element("video", attrs, null));
            }
            appendCaption(children, video.caption);
            if (children.length() == 0) return null;
            return element("figure", null, children);
        }
        if (block instanceof TL_iv.pageBlockAudio) {
            TL_iv.pageBlockAudio audio = (TL_iv.pageBlockAudio) block;
            JSONArray children = new JSONArray();
            String mediaUrl = mediaMap != null ? mediaMap.get("doc:" + audio.audio_id) : null;
            if (!TextUtils.isEmpty(mediaUrl)) {
                JSONObject attrs = new JSONObject();
                try { attrs.put("href", mediaUrl); } catch (JSONException ignored) {}
                children.put(element("a", attrs, new JSONArray(fileNameOf(mediaUrl))));
            }
            appendCaption(children, audio.caption);
            if (children.length() == 0) return null;
            return element("figure", null, children);
        }
        if (block instanceof TL_iv.pageBlockDocument) {
            TL_iv.pageBlockDocument document = (TL_iv.pageBlockDocument) block;
            JSONArray children = new JSONArray();
            String mediaUrl = mediaMap != null ? mediaMap.get("doc:" + document.document_id) : null;
            if (!TextUtils.isEmpty(mediaUrl)) {
                JSONObject attrs = new JSONObject();
                try { attrs.put("href", mediaUrl); } catch (JSONException ignored) {}
                children.put(element("a", attrs, new JSONArray(fileNameOf(mediaUrl))));
            }
            appendCaption(children, document.caption);
            if (children.length() == 0) return null;
            return element("figure", null, children);
        }

        if (block instanceof TL_iv.pageBlockEmbed) {
            TL_iv.pageBlockEmbed embed = (TL_iv.pageBlockEmbed) block;
            if (!TextUtils.isEmpty(embed.url)) {
                JSONObject attrs = new JSONObject();
                try { attrs.put("src", embed.url); } catch (JSONException ignored) {}
                JSONArray children = new JSONArray();
                children.put(element("iframe", attrs, null));
                appendCaption(children, embed.caption);
                return element("figure", null, children);
            }
            JSONArray children = inlineToNodes(embed.caption != null ? embed.caption.text : null);
            if (children.length() == 0) return null;
            return element("p", null, children);
        }

        if (block instanceof TL_iv.pageBlockMath) {
            String source = ((TL_iv.pageBlockMath) block).source;
            if (TextUtils.isEmpty(source)) return null;
            return element("pre", null, new JSONArray(source));
        }

        if (block instanceof TL_iv.pageBlockGroup) {
            JSONArray children = blocksToNodes(((TL_iv.pageBlockGroup) block).blocks, mediaMap);
            if (children.length() == 0) return null;
            JSONObject wrapper = new JSONObject();
            try {
                wrapper.put("tag", "p");
                wrapper.put("children", children);
            } catch (JSONException ignored) {}
            return wrapper;
        }

        if (block instanceof TL_iv.pageBlockCover) {
            return renderBlock(((TL_iv.pageBlockCover) block).cover, mediaMap);
        }

        if (block instanceof TL_iv.pageBlockDetails) {
            TL_iv.pageBlockDetails details = (TL_iv.pageBlockDetails) block;
            JSONArray children = new JSONArray();
            JSONArray titleNodes = inlineToNodes(details.title);
            if (titleNodes.length() > 0) children.put(element("p", null, titleNodes));
            JSONArray body = blocksToNodes(details.blocks, mediaMap);
            for (int i = 0; i < body.length(); i++) children.put(body.get(i));
            if (children.length() == 0) return null;
            JSONObject wrapper = new JSONObject();
            try {
                wrapper.put("tag", "aside");
                wrapper.put("children", children);
            } catch (JSONException ignored) {}
            return wrapper;
        }

        if (block instanceof TL_iv.pageBlockEmbedPost) {
            TL_iv.pageBlockEmbedPost post = (TL_iv.pageBlockEmbedPost) block;
            JSONArray children = blocksToNodes(post.blocks, mediaMap);
            appendCaption(children, post.caption);
            if (children.length() == 0) return null;
            return element("blockquote", null, children);
        }

        if (block instanceof TL_iv.pageBlockChannel) {
            TLGen_Chat channel = ((TL_iv.pageBlockChannel) block).channel;
            if (channel == null || TextUtils.isEmpty(channel.title)) return null;
            return element("p", null, new JSONArray(channel.title));
        }

        if (block instanceof TL_iv.pageBlockButtonRow) {
            TL_iv.pageBlockButtonRow row = (TL_iv.pageBlockButtonRow) block;
            JSONArray children = new JSONArray();
            if (row.buttons != null) {
                for (TL_keyboard.PageButton button : row.buttons) {
                    if (button == null) continue;
                    JSONArray btn = inlineToNodes(button.text);
                    if (btn.length() > 0) children.put(element("p", null, btn));
                }
            }
            if (children.length() == 0) return null;
            JSONObject wrapper = new JSONObject();
            try {
                wrapper.put("tag", "p");
                wrapper.put("children", children);
            } catch (JSONException ignored) {}
            return wrapper;
        }

        if (block instanceof TL_iv.pageBlockRelatedArticles) {
            TL_iv.pageBlockRelatedArticles related = (TL_iv.pageBlockRelatedArticles) block;
            JSONArray children = new JSONArray();
            JSONArray titleNodes = inlineToNodes(related.title);
            if (titleNodes.length() > 0) children.put(element("p", null, titleNodes));
            if (related.articles != null) {
                for (TLGen_PageRelatedArticle article : related.articles) {
                    if (article == null || TextUtils.isEmpty(article.url)) continue;
                    String label = !TextUtils.isEmpty(article.title) ? article.title : article.url;
                    JSONObject attrs = new JSONObject();
                    try { attrs.put("href", article.url); } catch (JSONException ignored) {}
                    children.put(element("a", attrs, new JSONArray(label)));
                }
            }
            if (children.length() == 0) return null;
            JSONObject wrapper = new JSONObject();
            try {
                wrapper.put("tag", "p");
                wrapper.put("children", children);
            } catch (JSONException ignored) {}
            return wrapper;
        }

        if (block instanceof TL_iv.pageBlockAuthorDate) {
            JSONArray children = inlineToNodes(((TL_iv.pageBlockAuthorDate) block).author);
            if (children.length() == 0) return null;
            return element("p", null, children);
        }

        if (block instanceof TL_iv.pageBlockTable) {
            TL_iv.pageBlockTable table = (TL_iv.pageBlockTable) block;
            JSONArray children = new JSONArray();
            JSONArray titleNodes = inlineToNodes(table.title);
            if (titleNodes.length() > 0) children.put(element("p", null, titleNodes));
            if (table.rows != null) {
                for (TLGen_PageTableRow row : table.rows) {
                    if (row.cells == null || row.cells.isEmpty()) continue;
                    StringBuilder line = new StringBuilder();
                    for (int c = 0; c < row.cells.size(); c++) {
                        if (c > 0) line.append(" | ");
                        line.append(RichTextStyle.plainOf(row.cells.get(c).text));
                    }
                    children.put(element("p", null, new JSONArray(line.toString())));
                }
            }
            if (children.length() == 0) return null;
            JSONObject wrapper = new JSONObject();
            try {
                wrapper.put("tag", "aside");
                wrapper.put("children", children);
            } catch (JSONException ignored) {}
            return wrapper;
        }

        JSONArray captionOnly = new JSONArray();
        appendCaption(captionOnly, block.caption);
        if (captionOnly.length() == 0) return null;
        return element("p", null, captionOnly);
    }

    private static String headingTag(TL_iv.PageBlock block) {
        if (block instanceof TL_iv.pageBlockTitle
                || block instanceof TL_iv.pageBlockHeader
                || block instanceof TL_iv.pageBlockHeading1
                || block instanceof TL_iv.pageBlockHeading2) {
            return "h3";
        }
        return "h4";
    }

    private static String fileNameOf(String url) {
        if (url == null) return "file";
        int slash = url.lastIndexOf('/');
        return (slash >= 0 && slash < url.length() - 1) ? url.substring(slash + 1) : url;
    }

    private static JSONArray listItems(java.util.ArrayList<TLGen_PageListItem> items, HashMap<String, String> mediaMap) throws JSONException {
        JSONArray out = new JSONArray();
        if (items == null) return out;
        for (TLGen_PageListItem item : items) {
            JSONArray children = new JSONArray();
            if (item instanceof TLGen_PageListItem_pageListItemText) {
                children = inlineToNodes(((TLGen_PageListItem_pageListItemText) item).text);
            } else if (item instanceof TLGen_PageListItem_pageListItemBlocks) {
                children = blocksToNodes(((TLGen_PageListItem_pageListItemBlocks) item).blocks, mediaMap);
            }
            if (children.length() == 0) continue;
            out.put(element("li", null, children));
        }
        return out;
    }

    private static JSONArray orderedListItems(TL_iv.pageBlockOrderedList list, HashMap<String, String> mediaMap) throws JSONException {
        JSONArray out = new JSONArray();
        if (list.items == null) return out;
        for (TLGen_PageListOrderedItem item : list.items) {
            JSONArray children = new JSONArray();
            if (item instanceof TLGen_PageListOrderedItem_pageListOrderedItemText) {
                children = inlineToNodes(((TLGen_PageListOrderedItem_pageListOrderedItemText) item).text);
            } else if (item instanceof TLGen_PageListOrderedItem_pageListOrderedItemBlocks) {
                children = blocksToNodes(((TLGen_PageListOrderedItem_pageListOrderedItemBlocks) item).blocks, mediaMap);
            }
            if (children.length() == 0) continue;
            out.put(element("li", null, children));
        }
        return out;
    }

    private static JSONArray blocksToNodes(java.util.ArrayList<TL_iv.PageBlock> blocks, HashMap<String, String> mediaMap) throws JSONException {
        JSONArray out = new JSONArray();
        if (blocks == null) return out;
        for (TL_iv.PageBlock block : blocks) {
            JSONObject node = renderBlock(block, mediaMap);
            if (node != null) out.put(node);
        }
        return out;
    }

    private static void appendCaption(JSONArray children, TLGen_PageCaption caption) throws JSONException {
        if (caption == null) return;
        JSONArray combined = new JSONArray();
        JSONArray text = inlineToNodes(caption.text);
        JSONArray credit = inlineToNodes(caption.credit);
        for (int i = 0; i < text.length(); i++) combined.put(text.get(i));
        for (int i = 0; i < credit.length(); i++) combined.put(credit.get(i));
        if (combined.length() == 0) return;
        children.put(element("figcaption", null, combined));
    }

    private static void appendCaption(JSONArray children, TL_iv.RichText caption) throws JSONException {
        if (caption == null) return;
        JSONArray combined = inlineToNodes(caption);
        if (combined.length() == 0) return;
        children.put(element("figcaption", null, combined));
    }

    private static JSONArray inlineToNodes(TL_iv.RichText rt) throws JSONException {
        JSONArray out = new JSONArray();
        appendInline(out, rt);
        return out;
    }

    private static void appendInline(JSONArray out, TL_iv.RichText rt) throws JSONException {
        if (rt == null || rt instanceof TL_iv.textEmpty) return;

        if (rt instanceof TL_iv.textConcat) {
            for (TL_iv.RichText child : ((TL_iv.textConcat) rt).texts) appendInline(out, child);
            return;
        }
        if (rt instanceof TL_iv.textPlain) {
            String text = ((TL_iv.textPlain) rt).text;
            if (!TextUtils.isEmpty(text)) out.put(text);
            return;
        }
        if (rt instanceof TL_iv.textCustomEmoji) {
            String alt = ((TL_iv.textCustomEmoji) rt).alt;
            if (!TextUtils.isEmpty(alt)) out.put(alt);
            return;
        }
        if (rt instanceof TL_iv.textMath) {
            String source = ((TL_iv.textMath) rt).source;
            if (!TextUtils.isEmpty(source)) out.put(source);
            return;
        }
        if (rt instanceof TL_iv.textUrl) {
            TL_iv.textUrl url = (TL_iv.textUrl) rt;
            JSONArray children = inlineToNodes(url.text);
            if (children.length() == 0) {
                if (!TextUtils.isEmpty(url.url)) out.put(url.url);
                return;
            }
            JSONObject attrs = new JSONObject();
            try { attrs.put("href", url.url); } catch (JSONException ignored) {}
            out.put(element("a", attrs, children));
            return;
        }
        if (rt instanceof TL_iv.textEmail) {
            TL_iv.textEmail email = (TL_iv.textEmail) rt;
            JSONArray children = inlineToNodes(email.text);
            if (children.length() == 0) {
                if (!TextUtils.isEmpty(email.email)) out.put(email.email);
                return;
            }
            JSONObject attrs = new JSONObject();
            try { attrs.put("href", "mailto:" + email.email); } catch (JSONException ignored) {}
            out.put(element("a", attrs, children));
            return;
        }
        if (rt instanceof TL_iv.textPhone) {
            TL_iv.textPhone phone = (TL_iv.textPhone) rt;
            JSONArray children = inlineToNodes(phone.text);
            if (children.length() == 0) {
                if (!TextUtils.isEmpty(phone.phone)) out.put(phone.phone);
                return;
            }
            JSONObject attrs = new JSONObject();
            try { attrs.put("href", "tel:" + phone.phone); } catch (JSONException ignored) {}
            out.put(element("a", attrs, children));
            return;
        }
        if (rt instanceof TL_iv.textDiff) {
            TL_iv.textDiff diff = (TL_iv.textDiff) rt;
            appendInline(out, RichTextStyle.isEmpty(diff.text) ? diff.old_text : diff.text);
            return;
        }
        if (rt instanceof TL_iv.textButton || rt instanceof TL_iv.textDate) {
            appendInline(out, rt.text);
            return;
        }

        JSONArray children = inlineToNodes(rt.text);
        if (children.length() == 0) return;

        String tag = null;
        if (rt instanceof TL_iv.textBold) tag = "strong";
        else if (rt instanceof TL_iv.textItalic) tag = "em";
        else if (rt instanceof TL_iv.textUnderline) tag = "u";
        else if (rt instanceof TL_iv.textStrike) tag = "s";
        else if (rt instanceof TL_iv.textFixed) tag = "code";
        else if (rt instanceof TL_iv.textSpoiler) tag = "i";

        if (tag == null) {
            for (int i = 0; i < children.length(); i++) out.put(children.get(i));
            return;
        }
        out.put(element(tag, null, children));
    }

    private static JSONObject element(String tag, JSONObject attrs, JSONArray children) {
        JSONObject node = new JSONObject();
        try {
            node.put("tag", tag);
            if (attrs != null) node.put("attrs", attrs);
            if (children != null) node.put("children", children);
        } catch (JSONException ignored) {}
        return node;
    }

    // ---- Telegraph API ----

    private static void ensureToken(int account, Utilities.Callback<String> callback) {
        String token = MomoConfig.preferences.getString(PREF_TOKEN, null);
        if (!TextUtils.isEmpty(token)) {
            if (callback != null) callback.run(token);
            return;
        }
        HashMap<String, String> params = new HashMap<>();
        params.put("short_name", shortNameFor(account));
        params.put("author_name", authorNameFor(account));
        postForm("createAccount", params, body -> {
            String accessToken = body.optString("access_token", null);
            if (!TextUtils.isEmpty(accessToken)) {
                MomoConfig.preferences.edit().putString(PREF_TOKEN, accessToken).apply();
            }
            if (callback != null) callback.run(accessToken);
        });
    }

    /** Refreshes the access token of the existing account (same account, new token). */
    private static void refreshToken(int account, Utilities.Callback<String> callback) {
        String token = MomoConfig.preferences.getString(PREF_TOKEN, null);
        if (TextUtils.isEmpty(token)) {
            ensureToken(account, callback);
            return;
        }
        HashMap<String, String> params = new HashMap<>();
        params.put("access_token", token);
        postForm("revokeAccessToken", params, body -> {
            String accessToken = body.optString("access_token", null);
            if (!TextUtils.isEmpty(accessToken)) {
                MomoConfig.preferences.edit().putString(PREF_TOKEN, accessToken).apply();
                if (callback != null) callback.run(accessToken);
                return;
            }
            // revoke failed (token already invalid) -> fall back to a fresh account
            MomoConfig.preferences.edit().remove(PREF_TOKEN).apply();
            ensureToken(account, callback);
        });
    }

    private static boolean isAuthError(String error) {
        if (TextUtils.isEmpty(error)) return false;
        String e = error.toLowerCase();
        return e.contains("token") || e.contains("auth") || e.contains("access");
    }

    private static String shortNameFor(int account) {
        try {
            TLGen_User user = UserConfig.getInstance(account).getCurrentUser();
            if (user != null) {
                String name = user.username;
                if (TextUtils.isEmpty(name)) name = user.first_name;
                if (!TextUtils.isEmpty(name)) {
                    String cleaned = name.replaceAll("[^A-Za-z0-9]", "");
                    if (cleaned.length() > 32) cleaned = cleaned.substring(0, 32);
                    if (cleaned.length() >= 3) return cleaned;
                }
            }
        } catch (Throwable ignored) {
        }
        return "nekox" + account;
    }

    private static String pageAuthorName(int account) {
        if (MomoConfig.postToTelegraphAnonymously.Bool()) return "Shared via Momogram";
        String name = null;
        try {
            TLGen_User user = UserConfig.getInstance(account).getCurrentUser();
            if (user != null) name = user.first_name;
        } catch (Throwable ignored) {
        }
        if (TextUtils.isEmpty(name)) return "via Momogram";
        return name + " via Momogram";
    }

    private static String authorNameFor(int account) {
        try {
            TLGen_User user = UserConfig.getInstance(account).getCurrentUser();
            if (user != null) {
                if (!TextUtils.isEmpty(user.first_name)) return user.first_name;
                if (!TextUtils.isEmpty(user.username)) return user.username;
            }
        } catch (Throwable ignored) {
        }
        return "NekoX";
    }

    private static void createPage(String accessToken, int account, String title, String content,
                                    Result callback) {
        HashMap<String, String> params = new HashMap<>();
        params.put("access_token", accessToken);
        params.put("title", title);
        params.put("author_name", pageAuthorName(account));
        params.put("content", content);
        params.put("return_content", "false");
        postForm("createPage", params, body -> {
            Log.d("030-telegraph", "createPage result: " + body);
            String error = body.optString("_error", null);
            String url = body.optString("url", null);
            if (TextUtils.isEmpty(url)) {
                String path = body.optString("path", null);
                if (!TextUtils.isEmpty(path)) url = "https://telegra.ph" + path;
            }
            if (callback != null) callback.onResult(TextUtils.isEmpty(url) ? null : url, error);
        });
    }

    private static void postForm(String method, HashMap<String, String> params,
                                 Utilities.Callback<JSONObject> callback) {
        FormBody.Builder form = new FormBody.Builder();
        if (params != null) {
            for (HashMap.Entry<String, String> e : params.entrySet()) {
                form.add(e.getKey(), e.getValue());
            }
        }
        Request request = new Request.Builder()
                .url(API_BASE + "/" + method)
                .post(form.build())
                .build();
        CLIENT.newCall(request).enqueue(new Callback() {
            @Override
            public void onResponse(Call call, Response response) {
                try {
                    String bodyStr = response.body() != null ? response.body().string() : "";
                    JSONObject json = new JSONObject(bodyStr);
                    JSONObject result = json.optBoolean("ok", false) ? json.optJSONObject("result") : null;
                    if (result == null) {
                        String error = json.optString("error", "?");
                        Log.d("030-telegraph", method + " error: " + error);
                        result = new JSONObject();
                        try {
                            result.put("_error", error);
                        } catch (JSONException ignored) {
                        }
                    }
                    if (callback != null) callback.run(result);
                } catch (Exception e) {
                    Log.e("030-telegraph", method + " error", e);
                    if (callback != null) callback.run(new JSONObject());
                }
            }

            @Override
            public void onFailure(Call call, java.io.IOException e) {
                Log.e("030-telegraph", method + " failed", e);
                if (callback != null) callback.run(new JSONObject());
            }
        });
    }
}