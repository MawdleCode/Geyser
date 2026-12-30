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

package org.geysermc.geyser.network.bedrock;

import io.netty.channel.Channel;
import lombok.Getter;
import lombok.Setter;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.BedrockSession;
import org.cloudburstmc.protocol.bedrock.BedrockSessionFactory;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.packet.SubClientLoginPacket;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.session.GeyserSession;

import java.net.SocketAddress;

public class GeyserBedrockPeer extends BedrockPeer {
    private SocketAddress proxiedAddress;
    /**
     * The session of the player who owns the connection. Split-screen guests share it.
     */
    @Getter @Setter
    private @Nullable GeyserSession primarySession;

    public GeyserBedrockPeer(Channel channel, BedrockSessionFactory sessionFactory) {
        super(channel, sessionFactory);
    }

    @Override
    protected void onBedrockPacket(BedrockPacketWrapper wrapper) {
        // A console can name the local player as the sender, the target, or both
        if (wrapper.getTargetSubClientId() == 0 && wrapper.getSenderSubClientId() != 0) {
            wrapper.setTargetSubClientId(wrapper.getSenderSubClientId());
        }

        int slot = wrapper.getTargetSubClientId();
        if (slot == 0) {
            super.onBedrockPacket(wrapper);
            return;
        }

        try {
            if (wrapper.getPacket() instanceof SubClientLoginPacket) {
                // The slot's last guest left without a word, so the new login must not reach their session
                leaveSilently(this.sessions.get(slot), "Split-screen slot was taken over by a new login");
            }
            super.onBedrockPacket(wrapper);
        } catch (Throwable t) {
            // Left to the pipeline, this would close the connection of everyone on the console
            GeyserImpl.getInstance().getLogger().error("Exception caught in split-screen slot " + slot, t);
            GeyserSession guest = guestOf(this.sessions.get(slot));
            if (guest != null && !guest.isClosed()) {
                guest.disconnect("An internal error occurred!");
            }
        }
    }

    /**
     * Ends the session of a guest the console already considers gone, so it isn't sent a disconnect screen.
     */
    void leaveSilently(@Nullable BedrockSession session, String reason) {
        GeyserSession guest = guestOf(session);
        if (guest != null) {
            guest.getUpstream().detachGuest();
            guest.disconnect(reason);
        }
    }

    private static @Nullable GeyserSession guestOf(@Nullable BedrockSession session) {
        return session != null && session.isSubClient() && session.getPacketHandler() instanceof LoggingPacketHandler handler
            ? handler.session : null;
    }

    /**
     * Frees the slot of a guest that left. The connection stays up for the other players on the console.
     */
    public void removeGuest(BedrockSession session) {
        if (!session.isSubClient()) {
            throw new IllegalArgumentException("The primary session can't be removed from its connection");
        }
        if (this.isOnEventLoop()) {
            this.removeSession(session);
        } else {
            this.executeOnEventLoop(() -> this.removeSession(session));
        }
    }

    public SocketAddress getRealAddress() {
        SocketAddress proxied = this.proxiedAddress;
        return proxied == null ? this.getSocketAddress() : proxied;
    }

    public void setProxiedAddress(SocketAddress proxiedAddress) {
        this.proxiedAddress = proxiedAddress;
    }
}
