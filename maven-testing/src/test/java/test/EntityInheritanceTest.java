/*
 * Copyright (C) 2023 Hal Hildebrand. All rights reserved.
 *
 * This file is part of the Prime Mover Event Driven Simulation Framework.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package test;

import com.hellblazer.primeMover.annotations.Blocking;
import com.hellblazer.primeMover.annotations.Entity;
import com.hellblazer.primeMover.annotations.Transformed;
import com.hellblazer.primeMover.api.EntityReference;
import com.hellblazer.primeMover.api.Kronos;
import com.hellblazer.primeMover.controllers.SimulationController;
import inheritance.BaseEntity;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Entities that extend other entities, through classes transformed by the plugin.
 */
public class EntityInheritanceTest {
    static final List<String> SEEN = new ArrayList<>();

    @Entity
    public static class Middle extends BaseEntity {
        public void alpha() {
            ran.add("Middle.alpha");
            super.alpha();
        }

        public void gamma() {
            ran.add("Middle.gamma");
        }
    }

    /** Neither an entity nor transformed */
    public static class Plain extends Middle {
        public void plain() {
            ran.add("Plain.plain");
        }
    }

    @Entity
    public static class Leaf extends Plain {
        public void aardvark() {
            ran.add("Leaf.aardvark");
        }

        public String name() {
            return "leaf of " + super.name();
        }

        public void ask() {
            ran.add(name());
        }
    }

    @Entity
    public static class NoEventsOfItsOwn extends BaseEntity {
    }

    @Entity
    public static abstract class Shape {
        public abstract void draw();

        public void drawTwice() {
            draw();
            draw();
        }
    }

    @Entity
    public static class Square extends Shape {
        public void draw() {
            Kronos.sleep(1);
            SEEN.add("square");
        }
    }

    interface Animal {
        String sound();
    }

    static abstract class Pet implements Animal {
    }

    static class Dog extends Pet {
        public String sound() {
            return "woof";
        }
    }

    static class Cat extends Pet {
        public String sound() {
            return "meow";
        }
    }

    /** Both branches leave a class of ours on the stack, whose common superclass has to be found */
    @Entity
    public static class Merge {
        public void choose(boolean dog) {
            Pet pet = dog ? new Dog() : new Cat();
            Kronos.sleep(1);
            SEEN.add(pet.sound());
        }
    }

    @Entity
    public static class Typed {
        @Deprecated
        public List<String> convert(Map<String, Integer> map) throws IOException {
            return null;
        }
    }

    interface Thing {
        String label();
    }

    record Grass(String label) implements Thing {
    }

    interface Creature<T extends Thing> {
        void act(T target);

        void contact(Creature<?> other);

        List<T> eat(List<T> food);
    }

    interface Hunter<T extends Thing> extends Creature<T> {
    }

    @Entity({ Creature.class })
    public static class Animate<T extends Thing> implements Creature<T> {
        public void act(T target) {
            Kronos.sleep(1);
            SEEN.add("Animate.act " + target.label());
        }

        public void contact(Creature<?> other) {
            SEEN.add("Animate.contact");
        }

        public List<T> eat(List<T> food) {
            Kronos.blockingSleep(5);
            return food;
        }

        public void notAnEvent() {
            SEEN.add("notAnEvent");
        }
    }

    /** The overridden act has narrower types, so the compiler adds a bridge to it */
    @Entity({ Creature.class })
    public static class Prey extends Animate<Grass> {
        public void act(Grass target) {
            SEEN.add("Prey.act " + target.label());
            super.act(target);
        }
    }

    @Entity({ Creature.class })
    public static class Predator<T extends Thing> extends Animate<T> implements Hunter<T> {
        public void contact(Creature<?> other) {
            SEEN.add("Predator.contact");
        }
    }

    @Entity({ Creature.class })
    public static class OnlyAHunter implements Hunter<Grass> {
        public void act(Grass target) {
            SEEN.add("OnlyAHunter.act");
        }

        public void contact(Creature<?> other) {
        }

        public List<Grass> eat(List<Grass> food) {
            return food;
        }
    }

    interface Dancer {
        void dance(long steps, String style, double tempo);

        int count();
    }

    /** Not an entity, so its methods are plain until one that extends it makes them events */
    public static class Performer {
        public void dance(long steps, String style, double tempo) {
            SEEN.add(getClass().getSimpleName() + " " + steps + " " + style + " " + tempo);
        }

        public int count() {
            Kronos.blockingSleep(2);
            return 3;
        }
    }

    @Entity({ Dancer.class })
    public static class Soloist extends Performer implements Dancer {
        public void ask() {
            SEEN.add("not an event");
        }
    }

    @Entity({ Dancer.class })
    public static class Principal extends Soloist {
        @Blocking
        public void perform() {
            SEEN.add(count() + " @ " + Kronos.currentTime());
        }
    }

    @Entity
    public static class Diner {
        public void dine(Creature<Grass> creature) {
            SEEN.add(creature.eat(List.of(new Grass("hay"))).get(0).label() + " @ " + Kronos.currentTime());
        }
    }

    private static void run(Runnable events) throws Exception {
        SEEN.clear();
        var controller = new SimulationController();
        Kronos.setController(controller);
        events.run();
        controller.eventLoop();
    }

    @Test
    public void inheritedEventsRunThemselves() throws Exception {
        var leaf = new Leaf();
        run(() -> {
            leaf.beta();
            leaf.gamma();
            leaf.aardvark();
            leaf.plain();
        });
        // plain() is not an event, so it runs when it is called
        assertEquals(List.of("Plain.plain", "BaseEntity.beta", "Middle.gamma", "Leaf.aardvark"), leaf.ran);
    }

    @Test
    public void superRunsTheOverriddenEvent() throws Exception {
        var middle = new Middle();
        run(middle::alpha);
        assertEquals(List.of("Middle.alpha", "BaseEntity.alpha"), middle.ran);
    }

    @Test
    public void superReturnsTheOverriddenValue() throws Exception {
        var leaf = new Leaf();
        run(leaf::ask);
        assertEquals(List.of("leaf of base"), leaf.ran);
    }

    @Test
    public void overridesRunThroughTheSuperclassType() throws Exception {
        BaseEntity leaf = new Leaf();
        run(leaf::alpha);
        assertEquals(List.of("Middle.alpha", "BaseEntity.alpha"), leaf.ran);
    }

    @Test
    public void anEntityCanInheritAllItsEvents() throws Exception {
        var entity = new NoEventsOfItsOwn();
        run(entity::beta);
        assertEquals(List.of("BaseEntity.beta"), entity.ran);
    }

    @Test
    public void signaturesMatchTheEvents() {
        EntityReference leaf = (EntityReference) (Object) new Leaf();
        var signatures = new ArrayList<String>();
        for (int i = 0; i < 8; i++) {
            signatures.add(leaf.__signatureFor(i).replaceAll(".*[.$]([^.$]+: ).* (.*)\\(.*", "$1$2"));
        }
        assertEquals(List.of("BaseEntity: alpha", "BaseEntity: beta", "BaseEntity: name", "Middle: alpha",
                             "Middle: gamma", "Leaf: aardvark", "Leaf: ask", "Leaf: name"), signatures);
        assertThrows(IllegalArgumentException.class, () -> leaf.__signatureFor(8));
        assertThrows(IllegalArgumentException.class, () -> leaf.__invoke(8, new Object[0]));
    }

    @Test
    public void abstractEventsRunTheImplementation() throws Exception {
        run(() -> new Square().drawTwice());
        assertEquals(List.of("square", "square"), SEEN);
    }

    @Test
    public void eventsCanMergeTheApplicationsOwnClasses() throws Exception {
        run(() -> {
            new Merge().choose(true);
            new Merge().choose(false);
        });
        assertEquals(List.of("woof", "meow"), SEEN);
    }

    @Test
    public void genericEntitiesInheritAndOverrideInterfaceEvents() throws Exception {
        var prey = new Prey();
        Creature<Grass> asCreature = prey;
        var predator = new Predator<Grass>();
        run(() -> {
            prey.act(new Grass("a"));
            asCreature.act(new Grass("b"));
            prey.contact(predator);
            predator.contact(prey);
            predator.act(new Grass("c"));
            predator.notAnEvent();
            SEEN.add("posted");
        });
        assertEquals(List.of("notAnEvent", "posted", "Prey.act a", "Prey.act b", "Animate.contact", "Predator.contact",
                             "Animate.act c", "Animate.act a", "Animate.act b"),
                     SEEN);
    }

    @Test
    public void inheritedInterfaceEventsReturnValues() throws Exception {
        run(() -> new Diner().dine(new Prey()));
        assertEquals(List.of("hay @ 5"), SEEN);
    }

    @Test
    public void theEntityInterfaceCanBeImplementedThroughAnother() throws Exception {
        run(() -> {
            new OnlyAHunter().act(new Grass("a"));
            SEEN.add("posted");
        });
        assertEquals(List.of("posted", "OnlyAHunter.act"), SEEN);
    }

    @Test
    public void aPlainSuperclassCanImplementTheEvents() throws Exception {
        run(() -> {
            new Performer().dance(1, "plain", 0.5);
            new Soloist().dance(2, "tap", 1.5);
            new Principal().dance(3, "waltz", 2.5);
            SEEN.add("posted");
        });
        assertEquals(List.of("Performer 1 plain 0.5", "posted", "Soloist 2 tap 1.5", "Principal 3 waltz 2.5"), SEEN);

        run(() -> Kronos.run(() -> new Principal().perform()));
        assertEquals(List.of("3 @ 2"), SEEN);
    }

    @Test
    public void genericClassesStayGeneric() throws Exception {
        assertEquals("T", Animate.class.getTypeParameters()[0].getName());
        assertEquals(Thing.class, Animate.class.getTypeParameters()[0].getBounds()[0]);
        assertEquals("test.EntityInheritanceTest$Animate<test.EntityInheritanceTest$Grass>",
                     Prey.class.getGenericSuperclass().toString().replaceAll("test.EntityInheritanceTest\\.", ""));
        assertEquals("T", Animate.class.getMethod("act", Thing.class).getGenericParameterTypes()[0].toString());
        assertEquals("java.util.List<T>",
                     Animate.class.getMethod("eat", List.class).getGenericReturnType().toString());
    }

    @Test
    public void typeInformationIsKept() throws Exception {
        var method = Typed.class.getMethod("convert", Map.class);
        assertEquals("java.util.List<java.lang.String>", method.getGenericReturnType().toString());
        assertEquals("java.util.Map<java.lang.String, java.lang.Integer>",
                     method.getGenericParameterTypes()[0].toString());
        assertArrayEquals(new Class<?>[] { IOException.class }, method.getExceptionTypes());
        assertTrue(method.isAnnotationPresent(Deprecated.class));
        assertTrue(Typed.class.isAnnotationPresent(Entity.class));
        assertTrue(Typed.class.isAnnotationPresent(Transformed.class));
    }
}
