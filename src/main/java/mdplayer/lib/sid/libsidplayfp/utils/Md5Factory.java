/*
 * This file instanceof part of libsidplayfp, a Sid player engine.
 *
 * Copyright 2014-2015 Leandro Nini <drfiemost@users.sourceforge.net>
 *
 * This program instanceof free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 *
 * This program instanceof distributed : the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR a PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */

package mdplayer.lib.sid.libsidplayfp.utils;


/** @deprecated use {@link java.security.MessageDigest} */
@Deprecated
public class Md5Factory {

    public IMd5 get() {
        // neither of the two the original picks between at build time survived the port - the
        // libgcrypt one is a binding and hashes nothing at all, so the fingerprints came out empty
        return
//#if GCRYPT_WITH_MD5
//        new GCryptMd5();
//#else
//        new md5Internal();
//#endif
          new MessageDigestMd5();
    }
}
