package com.discord.socialsdk.rpc;

// Local Discord app RPC callback contract (Social SDK binder ABI).
interface IDiscordRpcCallback {
    void onFrame(String frame);
    void onClose(int code, String reason);
}
