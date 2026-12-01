package uk.hamdigital.rig

import uk.hamdigital.core.RigModels

internal data class IcomConnectPorts(val control: Int, val serial: Int, val audio: Int)

internal fun requiresIcomGateway(modelId: String): Boolean = RigModels.byId(modelId)?.hasLan == false

internal fun effectiveIcomPorts(modelId: String, control: Int, serial: Int, audio: Int): IcomConnectPorts =
    if (requiresIcomGateway(modelId)) {
        IcomConnectPorts(50001, 50002, 50003)
    } else {
        IcomConnectPorts(control, serial, audio)
    }
