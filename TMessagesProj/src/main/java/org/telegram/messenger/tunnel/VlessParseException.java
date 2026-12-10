package org.telegram.messenger.tunnel;

/**
 * vless 链接解析/配置生成过程中的可读错误。
 *
 * 设计目标：用户粘错链接时，必须能告诉他<b>具体哪个字段</b>错了，
 * 而不是一句"连接失败"。所有 message 都是给用户看的中文。
 */
public class VlessParseException extends Exception {

    private final String field;

    public VlessParseException(String field, String message) {
        super(message);
        this.field = field == null ? "" : field;
    }

    /** 出错的字段名（如 "pbk"、"port"），可能为空。 */
    public String getField() {
        return field;
    }
}
