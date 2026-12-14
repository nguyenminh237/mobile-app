package com.rinminh.backend_app.voice.client;

/** Text and context -> extraction JSON; excludes transcript, status and financial writes. */
@FunctionalInterface
public interface TextDraftParserClient {
    String parse(TextDraftParserRequest request) throws Exception;
}
