/*
 * Copyright (c) 2019-2026 GeyserMC. http://geysermc.org
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 *
 * @author GeyserMC
 * @link https://github.com/GeyserMC/Geyser
 */

package org.geysermc.geyser.network.bedrock.splitscreen;

import org.geysermc.geyser.configuration.GeyserConfig.SplitScreenConfig;
import org.geysermc.geyser.network.bedrock.splitscreen.SplitScreenIdentity.Decision;
import org.geysermc.geyser.text.AsteriskSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.interfaces.InterfaceDefaultOptions;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

import java.io.BufferedReader;
import java.io.StringReader;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SplitScreenIdentityTest {
    private static final String HOST = "2533274900000001";
    private static final String GUEST = "2533274900000002";
    private static final String OTHER = "2533274900000003";
    // Larger than a long, as the IDs of a Switch are
    private static final String PROFILE_ID = "16435158000000000001";

    private static final String CONFIG = """
        hosts:
          - xuid: 2533274900000001
            guests:
              - profile: "Papa"
                xuid: "2533274900000002"
                name: "Guest"
              - profile: 16435158000000000001
                xuid: "2533274900000002"
                name: "Guest"
          - xuid: "2533274900000003"
        """;

    @AfterEach
    void resetSensitivity() {
        AsteriskSerializer.showSensitive = false;
    }

    private static SplitScreenConfig config(String yaml) throws Exception {
        return YamlConfigurationLoader.builder()
            .source(() -> new BufferedReader(new StringReader(yaml)))
            .defaultOptions(InterfaceDefaultOptions::addTo)
            .build().load().get(SplitScreenConfig.class);
    }

    private static Decision decide(String host, boolean signed, String xuid, String name, String profile, String... online) throws Exception {
        return SplitScreenIdentity.decide(config(CONFIG).hosts(), host, signed, xuid, name, List.of(profile), Set.of(online)::contains);
    }

    @Test
    void profileTellsGuestsApart() throws Exception {
        // As a Switch sends it: signed, but with the host's identity
        assertEquals(GUEST, decide(HOST, true, HOST, "Host", " papa ").xuid());
        assertEquals("Guest", decide(HOST, true, HOST, "Host", PROFILE_ID).name());
        assertFalse(decide(HOST, true, HOST, "Host", PROFILE_ID).signed());
        assertNotNull(decide(HOST, true, HOST, "Host", "Friend").refusal());
        assertNotNull(decide(HOST, true, HOST, "Host", "").refusal());
    }

    @Test
    void signedGuestKeepsTheirIdentity() throws Exception {
        assertEquals(Decision.accept(OTHER, "Other", true), decide(HOST, true, OTHER, "Other", "Papa"));
    }

    @Test
    void unsignedClaimIsNeverUsed() throws Exception {
        assertEquals(GUEST, decide(HOST, false, OTHER, "Other", "Papa").xuid());
        assertNull(decide(HOST, false, GUEST, "Guest", "").xuid());
    }

    @Test
    void onlyListedHostsBringGuests() throws Exception {
        assertNotNull(decide("2533274900000009", true, GUEST, "Guest", "Papa").refusal());
        assertNotNull(decide(OTHER, false, null, null, "Papa").refusal());
        assertTrue(config("{}").hosts().isEmpty());
    }

    @Test
    void onlinePlayerIsNotDoubled() throws Exception {
        assertNotNull(decide(HOST, true, HOST, "Host", "Papa", GUEST).refusal());
        assertNotNull(decide(HOST, true, GUEST, "Guest", "", GUEST).refusal());
    }

    @Test
    void dumpDoesNotShowPlayers() throws Exception {
        for (boolean full : new boolean[]{false, true}) {
            AsteriskSerializer.showSensitive = full;
            CommentedConfigurationNode node = CommentedConfigurationNode.root(AsteriskSerializer.dumpOptions());
            node.set(config(CONFIG));

            assertEquals("***", node.node("hosts", 0, "xuid").getString());
            assertEquals("***", node.node("hosts", 0, "guests", 1, "profile").getString());
            assertFalse(node.toString().contains(HOST));
            assertFalse(node.toString().contains(GUEST));
        }
    }
}
