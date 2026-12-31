package com.ace.nova

import org.json.JSONObject

// "build apk" from the Linux Mint cloud terminal: dispatches the mint-apk workflow,
// which compiles Nova + Novex inside the Mint container and publishes the full APKs.
object GhApk {
    fun dispatch(token: String, runId: String) {
        val b = JSONObject().put("ref", "main").put("inputs", JSONObject().put("run_id", runId))
        Gh.api("POST", "https://api.github.com/repos/amkderb/nova/actions/workflows/mint-apk.yml/dispatches", token, b.toString())
    }
}
