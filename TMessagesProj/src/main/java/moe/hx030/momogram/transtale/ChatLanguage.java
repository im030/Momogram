package moe.hx030.momogram.transtale;

import android.util.Log;

import org.dizitart.no2.collection.Document;
import org.dizitart.no2.common.mapper.NitriteMapper;
import org.dizitart.no2.repository.annotations.Id;
import org.dizitart.no2.repository.annotations.Index;

import moe.hx030.momogram.util.StrUtil;

// @Index("chatId")
@Index(fields = {"chatId"})
public class ChatLanguage {

    // @Id
    @Id
    public long chatId;

    public String language;

    public Boolean alwaysTranslateBeforeSend;

    /** Source language code for this chat; null means "not set" (use the global default), "" means explicit Auto. */
    public String fromLanguage;

    public ChatLanguage() {
    }

    public ChatLanguage(long chatId, String language, boolean alwaysTranslateBeforeSend) {
        this(chatId, language, alwaysTranslateBeforeSend, null);
    }

    public ChatLanguage(long chatId, String language, boolean alwaysTranslateBeforeSend, String fromLanguage) {
        this.chatId = chatId;
        this.language = language;
        this.alwaysTranslateBeforeSend = alwaysTranslateBeforeSend;
        this.fromLanguage = fromLanguage;
    }

    // @Override
    public Document write(NitriteMapper mapper) {
        Document document = Document.createDocument();
        document.put("chatId", chatId);
        document.put("language", language);
        document.put("alwaysTranslateBeforeSend", alwaysTranslateBeforeSend);
        document.put("fromLanguage", fromLanguage);
        return document;
    }

    // @Override
    public void read(NitriteMapper mapper, Document document) {
        chatId = ((long) document.get("chatId"));
        language = ((String) document.get("language"));
        if (document.containsKey("alwaysTranslateBeforeSend")) {
            alwaysTranslateBeforeSend = (Boolean) document.get("alwaysTranslateBeforeSend");
        } else {
            alwaysTranslateBeforeSend = false;
        }
        fromLanguage = document.containsKey("fromLanguage") ? (String) document.get("fromLanguage") : null;
    }

}
