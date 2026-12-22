package com.github.vanes430.eventcore.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

/** MiniMessage parsing service owned by eventcore. */
public final class MiniMessageService {

    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    public MiniMessage getMiniMessage() {
        return miniMessage;
    }

    public Component parse(final String miniMessageString) {
        return miniMessage.deserialize(miniMessageString);
    }

    public Component parse(final String miniMessageString, final String key, final String value) {
        return parse(miniMessageString, Placeholder.unparsed(key, value));
    }

    public Component parse(final String miniMessageString, final TagResolver... resolvers) {
        return miniMessage.deserialize(miniMessageString, resolvers);
    }
}
