package com.discord.socialsdk.rpc;

import com.discord.socialsdk.rpc.IDiscordRpcCallback;
import com.discord.socialsdk.rpc.IDiscordRpcConnection;

// Service exposed by the installed Discord Android app for local Rich Presence.
interface IDiscordRpcService {
    IDiscordRpcConnection connect(long applicationId, String rpcVersion, IDiscordRpcCallback callback);
}
