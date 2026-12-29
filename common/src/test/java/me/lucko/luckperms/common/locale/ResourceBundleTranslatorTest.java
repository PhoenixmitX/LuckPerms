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
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.util.Locale;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class ResourceBundleTranslatorTest {

    private final ResourceBundleTranslator translator = new ResourceBundleTranslator(Key.key("luckperms", "test"), Locale.ENGLISH);

    private String translate(String key, Locale locale) {
        return this.translator.translate(key, locale).toPattern();
    }

    private static ResourceBundle bundle(String contents) throws IOException {
        return new PropertyResourceBundle(new StringReader(contents));
    }

    @Test
    public void testLocaleFallback() throws IOException {
        this.translator.registerAll(Locale.ENGLISH, bundle("a=english\nb=english"));
        this.translator.registerAll(Locale.GERMAN, bundle("a=german"));
        this.translator.registerAll(Locale.GERMANY, bundle("c=germany"));

        assertEquals("german", translate("a", Locale.GERMAN));
        assertEquals("german", translate("a", Locale.GERMANY));
        assertEquals("english", translate("b", Locale.GERMANY));
        assertEquals("english", translate("a", Locale.FRANCE));
        assertEquals("germany", translate("c", Locale.GERMANY));
        assertNull(this.translator.translate("c", Locale.FRANCE));
        assertNull(this.translator.translate("d", Locale.ENGLISH));
    }

    @Test
    public void testFirstRegistrationWins() throws IOException {
        this.translator.registerAll(Locale.ENGLISH, bundle("a=custom"));

        assertThrows(IllegalArgumentException.class, () -> this.translator.registerAll(Locale.ENGLISH, bundle("a=base\nb=base")));
        assertEquals("custom", translate("a", Locale.ENGLISH));
        assertEquals("base", translate("b", Locale.ENGLISH));
    }

    @Test
    public void testInvalidFormatDoesNotAffectOthers() throws IOException {
        assertThrows(IllegalArgumentException.class, () -> this.translator.registerAll(Locale.ENGLISH, bundle("a={x}\nb=valid")));
        assertNull(this.translator.translate("a", Locale.ENGLISH));
        assertEquals("valid", translate("b", Locale.ENGLISH));
    }
}
