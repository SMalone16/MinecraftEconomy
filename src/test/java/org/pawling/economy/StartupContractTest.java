package org.pawling.economy;

import org.bukkit.event.EventHandler;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

class StartupContractTest {
    @Test void noLegacyLoginEventListener() {
        var handlers=Arrays.stream(EconomyPlugin.class.getDeclaredMethods())
            .filter(m->m.isAnnotationPresent(EventHandler.class)).toList();
        assertTrue(handlers.stream().anyMatch(m->Arrays.equals(m.getParameterTypes(),new Class<?>[]{AsyncPlayerPreLoginEvent.class})));
        assertFalse(handlers.stream().anyMatch(m->Arrays.stream(m.getParameterTypes())
            .anyMatch(t->t.getName().equals("org.bukkit.event.player.PlayerLoginEvent"))));
    }
    @Test void readinessIsVisibleToAsyncLogin() throws Exception {
        assertTrue(java.lang.reflect.Modifier.isVolatile(EconomyPlugin.class.getDeclaredField("ready").getModifiers()));
    }
    @Test void noManualIdentityGateInDefaults() throws Exception {
        try(var in=EconomyPlugin.class.getClassLoader().getResourceAsStream("config.yml")) {
            assertNotNull(in);
            String yaml=new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
            assertFalse(yaml.lines().anyMatch(line->line.stripLeading().startsWith("identity-reviewed:")));
        }
    }
}
