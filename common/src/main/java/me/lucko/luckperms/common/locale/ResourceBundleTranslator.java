/*
 * This file is part of LuckPerms, licensed under the MIT License.
 *
 *  Copyright (c) lucko (Luck) <luck@lucko.me>
 *  Copyright (c) contributors
 *
 *  Permission is hereby granted, free of charge, to any person obtaining a copy
 *  of this software and associated documentation files (the "Software"), to deal
 *  in the Software without restriction, including without limitation the rights
 *  to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 *  copies of the Software, and to permit persons to whom the Software is
 *  furnished to do so, subject to the following conditions:
 *
 *  The above copyright notice and this permission notice shall be included in all
 *  copies or substantial portions of the Software.
 *
 *  THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 *  IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 *  FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 *  AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 *  LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 *  OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 *  SOFTWARE.
 */

package me.lucko.luckperms.common.locale;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.translation.Translator;
import net.kyori.adventure.util.TriState;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A {@link Translator} for messages loaded from {@link ResourceBundle}s.
 *
 * <p>Adventure's own implementations are not used, because none of them is available in all of the
 * versions we need to support: TranslationRegistry was removed in 5.0, and its replacement
 * (TranslationStore) was only added in 4.20.</p>
 */
public final class ResourceBundleTranslator implements Translator {
    private final Key name;
    private final Locale defaultLocale;
    private final Map<String, Map<Locale, MessageFormat>> translations = new ConcurrentHashMap<>();

    public ResourceBundleTranslator(Key name, Locale defaultLocale) {
        this.name = name;
        this.defaultLocale = defaultLocale;
    }

    /**
     * Registers all of the translations in the given bundle.
     *
     * <p>Existing translations are not replaced. All valid entries are registered, even if an
     * exception is thrown.</p>
     *
     * @param locale the locale to register the translations for
     * @param bundle the bundle
     * @throws IllegalArgumentException if any of the entries were invalid or already registered
     */
    public void registerAll(Locale locale, ResourceBundle bundle) throws IllegalArgumentException {
        IllegalArgumentException firstError = null;
        int errorCount = 0;

        for (String key : bundle.keySet()) {
            try {
                register(key, locale, new MessageFormat(bundle.getString(key), locale));
            } catch (IllegalArgumentException e) {
                if (firstError == null) {
                    firstError = e;
                }
                errorCount++;
            }
        }

        if (errorCount == 1) {
            throw firstError;
        } else if (errorCount > 1) {
            throw new IllegalArgumentException("Invalid key (and " + (errorCount - 1) + " more)", firstError);
        }
    }

    private void register(String key, Locale locale, MessageFormat format) {
        Map<Locale, MessageFormat> formats = this.translations.computeIfAbsent(key, k -> new ConcurrentHashMap<>());
        if (formats.putIfAbsent(locale, format) != null) {
            throw new IllegalArgumentException("Translation already exists: " + key + " for " + locale);
        }
    }

    @Override
    public @NonNull Key name() {
        return this.name;
    }

    @Override
    public @NonNull TriState hasAnyTranslations() {
        return TriState.byBoolean(!this.translations.isEmpty());
    }

    @Override
    public @Nullable MessageFormat translate(@NonNull String key, @NonNull Locale locale) {
        Map<Locale, MessageFormat> formats = this.translations.get(key);
        if (formats == null) {
            return null;
        }

        MessageFormat format = formats.get(locale);
        if (format == null) {
            format = formats.get(new Locale(locale.getLanguage())); // try without country
        }
        if (format == null) {
            format = formats.get(this.defaultLocale);
        }
        return format;
    }
}
