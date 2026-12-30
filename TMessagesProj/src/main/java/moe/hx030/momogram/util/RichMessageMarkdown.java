// SPDX-License-Identifier: LicenseRef-AGPLNC-1.0
package moe.hx030.momogram.util;

import android.text.TextUtils;

import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.tgnet.tl.TL_iv;
import org.telegram.tgnet.tl.TL_keyboard;
import org.telegram.ui.iv.RichTextStyle;

import java.util.ArrayList;
import java.util.List;

public class RichMessageMarkdown {

    public static String toMarkdown(TLGen_RichMessage msg) {
        return toMarkdown(msg == null ? null : msg.blocks);
    }

    public static String toMarkdown(List<TL_iv.PageBlock> blocks) {
        final ArrayList<String> parts = new ArrayList<>();
        collectMarkdown(parts, blocks);
        return joinMarkdownParts(parts);
    }

    private static void collectMarkdown(ArrayList<String> out, List<TL_iv.PageBlock> blocks) {
        if (blocks == null) return;
        for (TL_iv.PageBlock block : blocks) {
            final String md = renderBlockMarkdown(block);
            if (md != null && !md.isEmpty()) out.add(md);
        }
    }

    private static String renderBlockMarkdown(TL_iv.PageBlock block) {
        if (block == null) return null;

        if (block instanceof TL_iv.pageBlockTitle) {
            return headingMarkdown(1, block.text);
        }
        if (block instanceof TL_iv.pageBlockSubtitle) {
            return headingMarkdown(2, block.text);
        }
        if (block instanceof TL_iv.pageBlockHeader) {
            return headingMarkdown(3, block.text);
        }
        if (block instanceof TL_iv.pageBlockSubheader) {
            return headingMarkdown(4, block.text);
        }
        if (block instanceof TL_iv.pageBlockHeading1) {
            return headingMarkdown(1, block.text);
        }
        if (block instanceof TL_iv.pageBlockHeading2) {
            return headingMarkdown(2, block.text);
        }
        if (block instanceof TL_iv.pageBlockHeading3) {
            return headingMarkdown(3, block.text);
        }
        if (block instanceof TL_iv.pageBlockHeading4) {
            return headingMarkdown(4, block.text);
        }
        if (block instanceof TL_iv.pageBlockHeading5) {
            return headingMarkdown(5, block.text);
        }
        if (block instanceof TL_iv.pageBlockHeading6) {
            return headingMarkdown(6, block.text);
        }

        if (block instanceof TL_iv.pageBlockParagraph
                || block instanceof TL_iv.pageBlockKicker
                || block instanceof TL_iv.pageBlockFooter
                || block instanceof TL_iv.pageBlockThinking) {
            return inlineMarkdown(block.text);
        }

        if (block instanceof TL_iv.pageBlockPreformatted) {
            final TL_iv.pageBlockPreformatted pre = (TL_iv.pageBlockPreformatted) block;
            final StringBuilder sb = new StringBuilder("```");
            if (pre.language != null && !pre.language.isEmpty()) sb.append(pre.language);
            sb.append('\n').append(RichTextStyle.plainOf(pre.text)).append("\n```");
            return sb.toString();
        }

        if (block instanceof TL_iv.pageBlockBlockquote) {
            final TL_iv.pageBlockBlockquote quote = (TL_iv.pageBlockBlockquote) block;
            return quoteMarkdown(inlineMarkdown(quote.text), quote.caption);
        }
        if (block instanceof TL_iv.pageBlockPullquote) {
            final TL_iv.pageBlockPullquote quote = (TL_iv.pageBlockPullquote) block;
            return quoteMarkdown(inlineMarkdown(quote.text), quote.caption);
        }
        if (block instanceof TL_iv.pageBlockBlockquoteBlocks) {
            final TL_iv.pageBlockBlockquoteBlocks quote = (TL_iv.pageBlockBlockquoteBlocks) block;
            return quoteMarkdown(joinMarkdown(quote.blocks), quote.caption);
        }

        if (block instanceof TL_iv.pageBlockList) {
            return listMarkdown(((TL_iv.pageBlockList) block).items);
        }
        if (block instanceof TL_iv.pageBlockOrderedList) {
            return orderedListMarkdown((TL_iv.pageBlockOrderedList) block);
        }

        if (block instanceof TL_iv.pageBlockTable) {
            return tableMarkdown((TL_iv.pageBlockTable) block);
        }

        if (block instanceof TL_iv.pageBlockMath) {
            final String source = ((TL_iv.pageBlockMath) block).source;
            if (TextUtils.isEmpty(source)) return null;
            return "$$" + source + "$$";
        }

        if (block instanceof TL_iv.pageBlockDivider) {
            return "---";
        }

        if (block instanceof TL_iv.pageBlockAuthorDate) {
            return inlineMarkdown(((TL_iv.pageBlockAuthorDate) block).author);
        }

        if (block instanceof TL_iv.pageBlockGroup) {
            return joinMarkdown(((TL_iv.pageBlockGroup) block).blocks);
        }

        if (block instanceof TL_iv.pageBlockDetails) {
            final TL_iv.pageBlockDetails details = (TL_iv.pageBlockDetails) block;
            final ArrayList<String> parts = new ArrayList<>();
            final String title = inlineMarkdown(details.title);
            if (!TextUtils.isEmpty(title)) parts.add(title);
            collectMarkdown(parts, details.blocks);
            return joinMarkdownParts(parts);
        }

        if (block instanceof TL_iv.pageBlockEmbedPost) {
            final TL_iv.pageBlockEmbedPost post = (TL_iv.pageBlockEmbedPost) block;
            final ArrayList<String> parts = new ArrayList<>();
            if (!TextUtils.isEmpty(post.author)) parts.add(post.author);
            collectMarkdown(parts, post.blocks);
            final String caption = captionMarkdown(post.caption);
            if (!TextUtils.isEmpty(caption)) parts.add(caption);
            return joinMarkdownParts(parts);
        }

        if (block instanceof TL_iv.pageBlockCover) {
            return renderBlockMarkdown(((TL_iv.pageBlockCover) block).cover);
        }

        if (block instanceof TL_iv.pageBlockEmbed) {
            final TL_iv.pageBlockEmbed embed = (TL_iv.pageBlockEmbed) block;
            final String caption = captionMarkdown(embed.caption);
            if (!TextUtils.isEmpty(caption)) return caption;
            if (!TextUtils.isEmpty(embed.url)) return '[' + embed.url + "](" + embed.url + ')';
            return null;
        }

        if (block instanceof TL_iv.pageBlockButtonRow) {
            final TL_iv.pageBlockButtonRow row = (TL_iv.pageBlockButtonRow) block;
            final ArrayList<String> parts = new ArrayList<>();
            if (row.buttons != null) {
                for (TL_keyboard.PageButton button : row.buttons) {
                    if (button == null) continue;
                    final String text = inlineMarkdown(button.text);
                    if (!TextUtils.isEmpty(text)) parts.add(text);
                }
            }
            return joinLines(parts);
        }

        if (block instanceof TL_iv.pageBlockChannel) {
            final TLGen_Chat channel = ((TL_iv.pageBlockChannel) block).channel;
            return channel != null ? channel.title : null;
        }

        if (block instanceof TL_iv.pageBlockRelatedArticles) {
            final TL_iv.pageBlockRelatedArticles related = (TL_iv.pageBlockRelatedArticles) block;
            final ArrayList<String> parts = new ArrayList<>();
            final String title = inlineMarkdown(related.title);
            if (!TextUtils.isEmpty(title)) parts.add(title);
            if (related.articles != null) {
                for (TLGen_PageRelatedArticle article : related.articles) {
                    if (article == null || TextUtils.isEmpty(article.url)) continue;
                    final String text = !TextUtils.isEmpty(article.title) ? article.title : article.url;
                    parts.add('[' + text + "](" + article.url + ')');
                }
            }
            return joinMarkdownParts(parts);
        }

        return captionMarkdown(block.caption);
    }

    private static String headingMarkdown(int level, TL_iv.RichText text) {
        final String inner = inlineMarkdown(text);
        if (TextUtils.isEmpty(inner)) return null;
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < level; i++) sb.append('#');
        sb.append(' ').append(inner);
        return sb.toString();
    }

    private static String listMarkdown(ArrayList<TLGen_PageListItem> items) {
        if (items == null || items.isEmpty()) return null;
        final ArrayList<String> lines = new ArrayList<>();
        for (TLGen_PageListItem item : items) {
            final String text = listItemMarkdown(item);
            if (text == null) continue;
            final String prefix = item.checkbox ? (item.checked ? "- [x] " : "- [ ] ") : "- ";
            lines.add(prefix + text);
        }
        return lines.isEmpty() ? null : joinLines(lines);
    }

    private static String orderedListMarkdown(TL_iv.pageBlockOrderedList list) {
        if (list.items == null || list.items.isEmpty()) return null;
        final ArrayList<String> lines = new ArrayList<>();
        int counter = list.start != 0 ? list.start : 1;
        for (TLGen_PageListOrderedItem item : list.items) {
            final String text = orderedItemMarkdown(item);
            if (text == null) {
                counter++;
                continue;
            }
            final String num = !TextUtils.isEmpty(item.num) ? item.num : String.valueOf(counter);
            lines.add(num + ". " + text);
            counter++;
        }
        return lines.isEmpty() ? null : joinLines(lines);
    }

    private static String listItemMarkdown(TLGen_PageListItem item) {
        if (item instanceof TLGen_PageListItem_pageListItemText) {
            return inlineMarkdown(((TLGen_PageListItem_pageListItemText) item).text);
        }
        if (item instanceof TLGen_PageListItem_pageListItemBlocks) {
            return indentContinuation(joinMarkdown(((TLGen_PageListItem_pageListItemBlocks) item).blocks), "  ");
        }
        return null;
    }

    private static String orderedItemMarkdown(TLGen_PageListOrderedItem item) {
        if (item instanceof TLGen_PageListOrderedItem_pageListOrderedItemText) {
            return inlineMarkdown(((TLGen_PageListOrderedItem_pageListOrderedItemText) item).text);
        }
        if (item instanceof TLGen_PageListOrderedItem_pageListOrderedItemBlocks) {
            return indentContinuation(joinMarkdown(((TLGen_PageListOrderedItem_pageListOrderedItemBlocks) item).blocks), "  ");
        }
        return null;
    }

    private static String tableMarkdown(TL_iv.pageBlockTable table) {
        final ArrayList<String> rowLines = new ArrayList<>();
        if (table.rows != null) {
            boolean first = true;
            for (TLGen_PageTableRow row : table.rows) {
                if (row.cells == null || row.cells.isEmpty()) continue;
                final StringBuilder line = new StringBuilder();
                for (int c = 0; c < row.cells.size(); c++) {
                    if (c > 0) line.append(" | ");
                    line.append(tableCellMarkdown(row.cells.get(c)));
                }
                rowLines.add(line.toString());
                if (first) {
                    final StringBuilder separator = new StringBuilder();
                    for (int c = 0; c < row.cells.size(); c++) {
                        if (c > 0) separator.append(" | ");
                        separator.append("---");
                    }
                    rowLines.add(separator.toString());
                    first = false;
                }
            }
        }
        if (rowLines.isEmpty()) return inlineMarkdown(table.title);
        final String title = inlineMarkdown(table.title);
        final StringBuilder sb = new StringBuilder();
        if (!TextUtils.isEmpty(title)) sb.append(title).append("\n\n");
        for (int i = 0; i < rowLines.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(rowLines.get(i));
        }
        return sb.toString();
    }

    private static String tableCellMarkdown(TLGen_PageTableCell cell) {
        return inlineMarkdown(cell.text).replace("|", "\\|").replace("\n", " ");
    }

    private static String quoteMarkdown(String inner, TL_iv.RichText caption) {
        final StringBuilder sb = new StringBuilder();
        if (!TextUtils.isEmpty(inner)) {
            final String[] textLines = inner.split("\n", -1);
            for (int i = 0; i < textLines.length; i++) {
                if (i > 0) sb.append('\n');
                sb.append("> ").append(textLines[i]);
            }
        }
        final String author = inlineMarkdown(caption);
        if (!TextUtils.isEmpty(author)) {
            if (sb.length() > 0) sb.append('\n');
            sb.append("> — ").append(author);
        }
        return sb.toString();
    }

    private static String captionMarkdown(TLGen_PageCaption caption) {
        if (caption == null) return null;
        final String text = inlineMarkdown(caption.text);
        final String credit = inlineMarkdown(caption.credit);
        if (TextUtils.isEmpty(text) && TextUtils.isEmpty(credit)) return null;
        if (TextUtils.isEmpty(credit)) return text;
        if (TextUtils.isEmpty(text)) return credit;
        return text + "\n" + credit;
    }

    private static String inlineMarkdown(TL_iv.RichText rt) {
        if (rt == null || rt instanceof TL_iv.textEmpty) {
            return "";
        }
        if (rt instanceof TL_iv.textConcat) {
            final StringBuilder sb = new StringBuilder();
            for (TL_iv.RichText child : ((TL_iv.textConcat) rt).texts) {
                sb.append(inlineMarkdown(child));
            }
            return sb.toString();
        }
        if (rt instanceof TL_iv.textPlain) {
            final String text = ((TL_iv.textPlain) rt).text;
            return text == null ? "" : text;
        }
        if (rt instanceof TL_iv.textCustomEmoji) {
            final String alt = ((TL_iv.textCustomEmoji) rt).alt;
            return alt == null ? "" : alt;
        }
        if (rt instanceof TL_iv.textMath) {
            final String source = ((TL_iv.textMath) rt).source;
            return TextUtils.isEmpty(source) ? "" : "$" + source + "$";
        }
        if (rt instanceof TL_iv.textUrl) {
            final TL_iv.textUrl url = (TL_iv.textUrl) rt;
            final String label = inlineMarkdown(url.text);
            if (TextUtils.isEmpty(url.url)) return label;
            return '[' + label + "](" + url.url + ')';
        }
        if (rt instanceof TL_iv.textEmail) {
            final TL_iv.textEmail email = (TL_iv.textEmail) rt;
            final String label = inlineMarkdown(email.text);
            if (TextUtils.isEmpty(email.email)) return label;
            return '[' + label + "](mailto:" + email.email + ')';
        }
        if (rt instanceof TL_iv.textPhone) {
            final TL_iv.textPhone phone = (TL_iv.textPhone) rt;
            final String label = inlineMarkdown(phone.text);
            if (TextUtils.isEmpty(phone.phone)) return label;
            return '[' + label + "](tel:" + phone.phone + ')';
        }
        if (rt instanceof TL_iv.textDiff) {
            final TL_iv.textDiff diff = (TL_iv.textDiff) rt;
            return RichTextStyle.isEmpty(diff.text) ? inlineMarkdown(diff.old_text) : inlineMarkdown(diff.text);
        }
        if (rt instanceof TL_iv.textButton || rt instanceof TL_iv.textDate) {
            return inlineMarkdown(rt.text);
        }
        final String inner = inlineMarkdown(rt.text);
        if (inner.isEmpty()) return inner;
        if (rt instanceof TL_iv.textBold) return "**" + inner + "**";
        if (rt instanceof TL_iv.textItalic) return "__" + inner + "__";
        if (rt instanceof TL_iv.textUnderline) return "_" + inner + "_";
        if (rt instanceof TL_iv.textStrike) return "~~" + inner + "~~";
        if (rt instanceof TL_iv.textFixed) return "`" + inner + "`";
        if (rt instanceof TL_iv.textSpoiler) return "||" + inner + "||";
        return inner;
    }

    private static String joinMarkdown(List<TL_iv.PageBlock> blocks) {
        final ArrayList<String> parts = new ArrayList<>();
        collectMarkdown(parts, blocks);
        return joinMarkdownParts(parts);
    }

    private static String joinMarkdownParts(ArrayList<String> parts) {
        if (parts.isEmpty()) return null;
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append('\n').append('\n');
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    private static String joinLines(ArrayList<String> lines) {
        if (lines.isEmpty()) return null;
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(lines.get(i));
        }
        return sb.toString();
    }

    private static String indentContinuation(String text, String indent) {
        if (text == null || text.isEmpty()) return text;
        final String[] lines = text.split("\n", -1);
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) sb.append(indent);
            sb.append(lines[i]);
            if (i < lines.length - 1) sb.append('\n');
        }
        return sb.toString();
    }
}