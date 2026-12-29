/**
 * (C) Copyright 2023 Hal Hildebrand. All Rights Reserved
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on
 * an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */
package com.chiralbehaviors.janus;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Which mixin a method goes to, for default methods, conflicts and nested interfaces, and what is injected where.
 */
public class MixInFormsTest {
    public interface Named {
        String name();

        default String greeting() {
            return prefix() + name();
        }

        private String prefix() {
            return "Hello " + separator();
        }

        static String separator() {
            return "";
        }
    }

    public interface Labelled {
        String name();

        String label();
    }

    public interface SubNamed extends Named {
        @Override
        String name();
    }

    public interface Marker {
    }

    public interface NamedThenLabelled extends Named, Labelled {
    }

    public interface LabelledThenNamed extends Labelled, Named {
    }

    public interface SubFirst extends SubNamed, Named {
    }

    public interface Marked extends Named, Marker {
    }

    public interface OwnName extends Named {
        @Override
        default String name() {
            return "own";
        }
    }

    public interface Primitives {
        double mix(long a, double b, int c, float d, boolean e);
    }

    public interface MorePrimitives extends Primitives {
    }

    public static class Base implements Named {
        @This
        private Named    composite;
        @Facet
        private Labelled friend;

        @Override
        public String name() {
            return "base";
        }
    }

    public static class Derived extends Base {
        @Override
        public String greeting() {
            return "Overridden";
        }
    }

    record Label(String name, String label) implements Labelled {
    }

    private static <T> T assemble(Class<T> composite, Object... mixIns) {
        return Composite.instance().assemble(composite, MixInFormsTest.class.getClassLoader(), mixIns);
    }

    @Test
    public void defaultMethodsAreTheMixIns() {
        assertEquals("Hello base", assemble(Marked.class, new Base()).greeting());
        assertEquals("Overridden", assemble(Marked.class, new Derived()).greeting());
    }

    @Test
    public void theLastInterfaceGetsASharedMethod() {
        var label = new Label("label's", "l");
        assertEquals("label's", assemble(NamedThenLabelled.class, label, new Base()).name());
        assertEquals("base", assemble(LabelledThenNamed.class, new Base(), label).name());
        assertEquals("l", assemble(LabelledThenNamed.class, new Base(), label).label());
    }

    @Test
    public void aSubinterfaceComesBeforeWhatItExtends() {
        SubNamed sub = () -> "sub";
        // Implements only Named, so it replaces the first as a Named, but not as a SubNamed
        assertEquals("sub", assemble(SubFirst.class, sub, new Base()).name());
    }

    @Test
    public void theCompositeCanImplementAMethodItself() {
        var own = assemble(OwnName.class, new Base());
        assertEquals("own", own.name());
        assertEquals("Hello base", own.greeting());
    }

    @Test
    public void theLastImplementationIsUsed() {
        Named other = () -> "other";
        assertEquals("other", assemble(Marked.class, new Base(), other).name());
        assertEquals("base", assemble(Marked.class, other, new Base()).name());
    }

    @Test
    public void inheritedFieldsAreInjected() {
        var derived = new Derived();
        var label = new Label("n", "l");
        var composite = assemble(NamedThenLabelled.class, derived, label);
        assertSame(composite, ((Base) derived).composite);
        assertSame(label, ((Base) derived).friend);
    }

    @Test
    public void argumentsKeepTheirPlaces() {
        Primitives primitives = (a, b, c, d, e) -> e ? a + b * 10 + c * 100 + d * 1000 : 0;
        assertEquals(4321.0, assemble(MorePrimitives.class, primitives).mix(1, 2, 3, 4, true));
    }

    @Test
    public void mixInsHaveToFit() {
        assertThrows(IllegalArgumentException.class, () -> assemble(NamedThenLabelled.class, new Base()));
        assertThrows(IllegalArgumentException.class, () -> assemble(Marked.class, new Base(), "not a mixin"));
        assertThrows(IllegalArgumentException.class, () -> assemble(Marked.class, new Base(), null));
    }

    public interface WithExtra extends Named {
        int extra();
    }

    public interface Source {
        Object get();
    }

    public interface NarrowedSource extends Source {
        @Override
        String get();
    }

    public interface Repeating extends Named {
        @Override
        String name();

        @Override
        String toString();

        @Override
        boolean equals(Object other);

        @Override
        int hashCode();
    }

    @Test
    public void ownMethodsNeedAnImplementation() {
        var extra = assertThrows(IllegalArgumentException.class, () -> assemble(WithExtra.class, new Base()));
        assertTrue(extra.getMessage().contains("extra()I"), extra.getMessage());
        Source source = () -> "source";
        assertThrows(IllegalArgumentException.class, () -> assemble(NarrowedSource.class, source));
        var repeating = assemble(Repeating.class, new Base());
        assertEquals("base", repeating.name());
        assertEquals(repeating, repeating);
        assertNotNull(repeating.toString());
    }

    interface Hidden {
        String hidden();
    }

    interface HiddenComposite extends Named, Hidden {
    }

    public interface VisibleComposite extends Named, Hidden {
    }

    private interface PrivateComposite extends Named {
    }

    @Test
    public void interfacesNeedNotBePublic() {
        Hidden hidden = () -> "hidden";
        assertEquals("hidden", assemble(HiddenComposite.class, new Base(), hidden).hidden());
        assertEquals("base", assemble(HiddenComposite.class, new Base(), hidden).name());
        assertEquals("hidden", assemble(VisibleComposite.class, new Base(), hidden).hidden());
        assertEquals("base", assemble(PrivateComposite.class, new Base()).name());
    }
}
