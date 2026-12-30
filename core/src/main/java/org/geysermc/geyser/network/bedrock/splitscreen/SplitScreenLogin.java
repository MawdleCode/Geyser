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

import com.google.gson.Gson;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.cloudburstmc.protocol.bedrock.data.auth.AuthPayload;
import org.cloudburstmc.protocol.bedrock.data.auth.AuthType;
import org.cloudburstmc.protocol.bedrock.data.auth.CertificateChainPayload;
import org.cloudburstmc.protocol.bedrock.data.auth.TokenPayload;
import org.cloudburstmc.protocol.bedrock.packet.SubClientLoginPacket;
import org.cloudburstmc.protocol.bedrock.util.ChainValidationResult;
import org.cloudburstmc.protocol.bedrock.util.EncryptionUtils;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.GeyserLogger;
import org.geysermc.geyser.session.GeyserSession;
import org.geysermc.geyser.session.auth.AuthData;
import org.geysermc.geyser.session.auth.BedrockClientData;
import org.geysermc.geyser.util.JsonUtils;
import org.jose4j.jws.JsonWebSignature;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Logs in a split-screen guest. Nothing here touches the codec, compression or encryption, as those belong to the
 * connection and are in use by the host.
 */
public final class SplitScreenLogin {
    private SplitScreenLogin() {
    }

    /**
     * @return whether the guest may join. When not, they have been disconnected with the reason.
     */
    public static boolean login(GeyserSession guest, SubClientLoginPacket packet) {
        String refusal;
        try {
            refusal = tryLogin(guest, packet);
        } catch (Exception e) {
            // The message of a token error holds the token itself, so it stays out of the log
            StackTraceElement[] trace = e.getStackTrace();
            guest.getGeyser().getLogger().error("Unable to log in a split-screen player: " + e.getClass().getName()
                + (trace.length == 0 ? "" : " at " + trace[0]));
            refusal = "The second player's sign-in couldn't be checked. Please try again.";
        }

        if (refusal != null) {
            guest.getGeyser().getLogger().info("Split screen: refused a player: " + refusal);
            guest.disconnect(refusal);
            return false;
        }
        return true;
    }

    private static @Nullable String tryLogin(GeyserSession guest, SubClientLoginPacket packet) throws Exception {
        GeyserImpl geyser = guest.getGeyser();
        GeyserLogger logger = geyser.getLogger();

        GeyserSession host = guest.getSplitScreenHost();
        if (host == null || host.isClosed() || !host.isSpawned()) {
            return "Wait until the first player is in the world, then try again.";
        }

        AuthPayload payload = packet.getAuthPayload();
        ChainValidationResult result = validate(payload);
        ChainValidationResult.IdentityData identity = identityOf(result);
        String xuid = identity == null ? null : identity.xuid;
        String name = identity == null ? null : identity.displayName;

        byte[] clientData = verifiedClientData(packet.getClientJwt(), result);
        boolean verified = clientData != null;
        if (!verified) {
            clientData = unverifiedPayload(packet.getClientJwt());
        }
        BedrockClientData data = JsonUtils.fromJson(clientData, BedrockClientData.class);
        List<String> profiles = Stream.of(data.getUsername(), data.getPlatformOnlineId(), data.getPlatformOfflineId())
            .filter(Objects::nonNull).toList();

        SplitScreenIdentity.Decision decision = SplitScreenIdentity.decide(geyser.config().splitScreen().hosts(),
            host.xuid(), result.signed(), xuid, name, profiles,
            other -> geyser.getSessionManager().isXuidAlreadyPending(other) || geyser.getSessionManager().sessionByXuid(other) != null);

        if (decision.refusal() != null) {
            // Consoles differ in what they say about a guest, and an admin needs it to fill in the configuration
            logger.info("Split screen: " + host.bedrockUsername() + "'s console sent a second player: type=" + payload.getAuthType()
                + ", signed=" + result.signed() + ", profile=" + describe(data) + ". The first player: xuid=" + host.xuid()
                + ", profile=" + describe(host.getClientData()));
            return decision.refusal();
        }
        logger.info("Split screen: " + decision.name() + " joins on " + host.bedrockUsername() + "'s console");

        // For anyone else it only holds the looks and controls of a player the host vouches for
        if (decision.signed() && !verified) {
            return "The second player's sign-in couldn't be checked. Please try again.";
        }
        data.setOriginalString(packet.getClientJwt());
        data.inheritFrom(host.getClientData());
        guest.setClientData(data);

        if (decision.signed() && payload instanceof TokenPayload tokenPayload) {
            // Used to upload their skin, which needs an identity of their own
            guest.setToken(tokenPayload.getToken());
        }

        String playerXuid = decision.xuid();
        Object issuedAt = result.rawIdentityClaims().get("iat");
        guest.setAuthData(new AuthData(
            decision.name(),
            // The same as the player gets on a device of their own
            UUID.nameUUIDFromBytes(("pocket-auth-1-xuid:" + playerXuid).getBytes(StandardCharsets.UTF_8)),
            playerXuid,
            issuedAt instanceof Number number ? number.longValue() : -1,
            decision.signed() ? identity.minecraftId : null));
        return null;
    }

    /**
     * {@link EncryptionUtils#validatePayload}, except that a fully authenticated token may leave out who it is for.
     */
    private static ChainValidationResult validate(AuthPayload payload) throws Exception {
        if (payload instanceof TokenPayload tokenPayload) {
            return EncryptionUtils.validateToken(payload.getAuthType(), tokenPayload.getToken());
        }
        if (payload instanceof CertificateChainPayload chainPayload) {
            List<String> chain = chainPayload.getChain();
            ChainValidationResult result = EncryptionUtils.validateChain(chain);
            if (payload.getAuthType() == AuthType.SELF_SIGNED && result.signed()) {
                throw new IllegalStateException("Signed chain claims to be self signed");
            }
            return result;
        }
        throw new IllegalArgumentException("Unsupported payload " + payload);
    }

    private static ChainValidationResult.@Nullable IdentityData identityOf(ChainValidationResult result) {
        try {
            return result.identityClaims().extraData;
        } catch (RuntimeException e) {
            // Thrown by a chain that has none
            return null;
        }
    }

    private static byte @Nullable [] verifiedClientData(String jwt, ChainValidationResult result) {
        try {
            return EncryptionUtils.verifyClientData(jwt, result.identityClaims().parsedIdentityPublicKey());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * What tells one console profile from another, to fill in the configuration. Quoted as names are free text.
     */
    private static String describe(BedrockClientData data) {
        return new Gson().toJson(Arrays.asList(data.getUsername(), data.getPlatformOnlineId(), data.getPlatformOfflineId()));
    }

    private static byte[] unverifiedPayload(String jwt) throws Exception {
        JsonWebSignature signature = new JsonWebSignature();
        signature.setCompactSerialization(jwt);
        return signature.getUnverifiedPayloadBytes();
    }
}
