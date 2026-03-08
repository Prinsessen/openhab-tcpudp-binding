/*
 * Copyright (c) 2010-2026 Contributors to the openHAB project
 *
 * See the NOTICE file(s) distributed with this work for additional
 * information.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.binding.tcpudp.internal;

import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingTypeUID;
import org.openhab.core.thing.binding.BaseThingHandlerFactory;
import org.openhab.core.thing.binding.ThingHandler;
import org.openhab.core.thing.binding.ThingHandlerFactory;
import org.osgi.service.component.annotations.Component;

/**
 * The {@link TcpUdpHandlerFactory} is responsible for creating thing handlers
 * for TCP and UDP connections.
 *
 * @author OpenHAB Community - Initial contribution
 */
@Component(service = ThingHandlerFactory.class, configurationPid = "binding.tcpudp")
@NonNullByDefault
public class TcpUdpHandlerFactory extends BaseThingHandlerFactory {

    private static final Set<ThingTypeUID> SUPPORTED_THING_TYPES = Set.of(TcpUdpBindingConstants.THING_TYPE_UDP,
            TcpUdpBindingConstants.THING_TYPE_TCP);

    @Override
    public boolean supportsThingType(ThingTypeUID thingTypeUID) {
        return SUPPORTED_THING_TYPES.contains(thingTypeUID);
    }

    @Override
    protected @Nullable ThingHandler createHandler(Thing thing) {
        ThingTypeUID thingTypeUID = thing.getThingTypeUID();

        if (TcpUdpBindingConstants.THING_TYPE_UDP.equals(thingTypeUID)) {
            return new UdpConnectionHandler(thing);
        } else if (TcpUdpBindingConstants.THING_TYPE_TCP.equals(thingTypeUID)) {
            return new TcpConnectionHandler(thing);
        }

        return null;
    }
}
