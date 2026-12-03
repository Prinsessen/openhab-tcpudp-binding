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

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * Backslash escapes as typed in the UI, a .things file, a Blockly text block or a sitemap: {@code \r}, {@code \n},
 * {@code \t} and {@code \\} (a literal backslash). Anything else after a backslash is kept as it is. Used for the
 * {@code delimiter} parameter and, since 1.0.2, for every command on the {@code send} channel.
 *
 * @author Nanna Agesen - Initial contribution
 */
@NonNullByDefault
public final class TcpUdpEscapes {

    private TcpUdpEscapes() {
    }

    public static String unescape(String s) {
        if (s.indexOf('\\') < 0) {
            return s;
        }
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(i + 1);
                switch (n) {
                    case 'r' -> b.append('\r');
                    case 'n' -> b.append('\n');
                    case 't' -> b.append('\t');
                    case '\\' -> b.append('\\');
                    default -> {
                        b.append(c).append(n);
                    }
                }
                i++;
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }
}
