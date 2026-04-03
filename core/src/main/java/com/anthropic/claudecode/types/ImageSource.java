package com.anthropic.claudecode.types;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Image source types
 * 图片来源类型
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = ImageSource.Base64.class, name = "base64"),
    @JsonSubTypes.Type(value = ImageSource.Url.class, name = "url")
})
public sealed interface ImageSource permits ImageSource.Base64, ImageSource.Url {

    record Base64(String data, String mediaType) implements ImageSource {}

    record Url(String url) implements ImageSource {}
}
