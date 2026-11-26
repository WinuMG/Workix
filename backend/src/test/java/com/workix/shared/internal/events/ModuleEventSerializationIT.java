package com.workix.shared.internal.events;

import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.events.core.EventSerializer;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every module event survives the trip through the event registry (sub-task 01.3.1): it is written as JSON with the
 * application's own serializer and read back as an equal event. Without this, a broken event would only show up
 * when the registry re-sends it after a failure or restart, and then never be delivered.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class ModuleEventSerializationIT {

    @Autowired
    EventSerializer serializer;

    @TestFactory
    Stream<DynamicTest> everyModuleEventRoundTripsThroughTheRegistry() {
        return ModuleEventTypes.all().stream().map(type -> DynamicTest.dynamicTest(type.getSimpleName(), () -> {
            Object event = ModuleEventTypes.sample(type);

            Object stored = serializer.serialize(event);

            assertThat(serializer.deserialize(stored, type)).isEqualTo(event);
        }));
    }
}
