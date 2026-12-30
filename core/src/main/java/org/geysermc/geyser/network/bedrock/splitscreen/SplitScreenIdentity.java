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

import org.checkerframework.checker.nullness.qual.Nullable;
import org.geysermc.geyser.configuration.GeyserConfig.SplitScreenGuest;
import org.geysermc.geyser.configuration.GeyserConfig.SplitScreenHost;

import java.util.List;
import java.util.function.Predicate;

/**
 * Decides who a split-screen guest is.
 */
final class SplitScreenIdentity {
    /**
     * @param signed whether Xbox vouched for the guest itself, rather than the host's configuration
     * @param refusal what to tell the guest, or null when accepted
     */
    record Decision(@Nullable String xuid, @Nullable String name, boolean signed, @Nullable String refusal) {
        static Decision accept(String xuid, String name, boolean signed) {
            return new Decision(xuid, name, signed, null);
        }

        static Decision refuse(String reason) {
            return new Decision(null, null, false, reason);
        }
    }

    private SplitScreenIdentity() {
    }

    /**
     * A console either sends the guest's own Xbox identity, or, when it has none for them, a token that is unsigned,
     * blank, or the host's own. The claims of the latter are never used.
     *
     * @param signed whether the guest's token was signed by Mojang
     * @param profiles what the host's console says about the profile the guest picked, trusted as far as the host is
     * @param online whether the player with an XUID is already playing
     */
    static Decision decide(List<SplitScreenHost> hosts, String hostXuid, boolean signed, @Nullable String xuid,
                           @Nullable String name, List<String> profiles, Predicate<String> online) {
        SplitScreenHost host = hosts.stream().filter(other -> hostXuid.equals(other.xuid())).findFirst().orElse(null);
        if (host == null) {
            return Decision.refuse("Split screen isn't set up for the first player on this console.");
        }

        Decision decision = null;
        if (signed && isXuid(xuid) && name != null && !name.isBlank() && !xuid.equals(hostXuid)) {
            decision = Decision.accept(xuid, name, true);
        } else {
            for (SplitScreenGuest guest : host.guests()) {
                if (matches(guest.profile(), profiles) && isXuid(guest.xuid()) && guest.name() != null && !guest.name().isBlank()) {
                    decision = Decision.accept(guest.xuid(), guest.name(), false);
                    break;
                }
            }
        }

        if (decision == null) {
            return Decision.refuse("The second player's console profile isn't set up for split screen on this server.");
        }
        if (decision.xuid().equals(hostXuid) || online.test(decision.xuid())) {
            return Decision.refuse(decision.name() + " is already playing.");
        }
        return decision;
    }

    private static boolean matches(@Nullable String profile, List<String> profiles) {
        return profile != null && !profile.isBlank()
            && profiles.stream().anyMatch(other -> profile.strip().equalsIgnoreCase(other.strip()));
    }

    private static boolean isXuid(@Nullable String xuid) {
        // Floodgate builds the player's UUID from it, and 0 is no one
        if (xuid == null || xuid.isEmpty() || xuid.length() > 19 || !xuid.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return false;
        }
        try {
            return Long.parseLong(xuid) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
