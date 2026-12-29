#!/usr/bin/env bash
# Makes the folder of a new capability, ready to build:   bash scripts/new_capability.sh wifi
# Nothing else has to be changed: the build finds the folder, and <name>-bindings.kt hands the capability to the app.
# What you can use and where you can plug in: docs/manual/CAPABILITIES.md. How it works: docs/manual/ADDING_A_FEATURE.md.
set -euo pipefail
cd "$(dirname "$0")/.."

NAME="${1:-}"
if ! [[ "$NAME" =~ ^[a-z][a-z0-9]*(-[a-z0-9]+)*$ ]]; then echo "Give a name in lower case, for example: bash scripts/new_capability.sh wifi" >&2; exit 1; fi
DIR="capabilities/$NAME"
if [ -e "$DIR" ]; then echo "$DIR exists already." >&2; exit 1; fi

PKG="${NAME//-/}"
SHORT="$(printf '%s' "$PKG" | tr -d '0-9')"
CLASS="$(printf '%s' "$NAME" | awk -F- '{ for (i = 1; i <= NF; i++) printf "%s%s", toupper(substr($i, 1, 1)), substr($i, 2) }')"
if grep -rqs --include=manifest.kt "shortName = \"$SHORT\"" capabilities; then echo "Another capability is already called \"$SHORT\" in the bus log. Take another name." >&2; exit 1; fi
MAIN="$DIR/src/main/kotlin/com/eevdf/capabilities/$PKG"
TEST="$DIR/src/test/kotlin/com/eevdf/capabilities/$PKG"
mkdir -p "$MAIN" "$TEST"

cat > "$DIR/build.gradle.kts" <<EOF
plugins {
    id("com.eevdf.android-library-convention")
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}
android {
    namespace = "com.eevdf.capabilities.$PKG"
    defaultConfig { minSdk = 31 }
}
dependencies {
    implementation(project(":kernel"))
    // A page of its own needs also: implementation(project(":capabilities:design-system")) and implementation(libs.androidx.appcompat)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
}
EOF

cat > "$MAIN/manifest.kt" <<EOF
package com.eevdf.capabilities.$PKG

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.Topic
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.Plug

/**
 * TODO one or two sentences: what this capability does, and what it does not know.
 */
object ${CLASS}Manifest : CapabilityManifest {
    override val capabilityId = "$NAME"
    override val shortName = "$SHORT"
    override val publishes: Set<Topic<*>> = emptySet()
    override val subscribes: Set<Topic<*>> = emptySet()

    /** What I offer. */
    override val serves: Set<Address> = setOf(
        Address("$NAME", "state.read"),   // is it on?   (every name needs its explanation; the rules: docs/manual/NAMES.md)
    )

    /** What I use of others; every command is in docs/manual/CAPABILITIES.md. */
    override val calls: Set<Address> = emptySet()

    /** Where I plug in, for example Plug("settings.menu", "My entry", call = Address("$NAME", "state.read")). */
    override val plugs: List<Plug> = emptyList()

    override fun fallbackWhenUnavailable(topic: Topic<*>) {
        // If unavailable: TODO what the person notices.
    }
}
EOF

cat > "$MAIN/$NAME-endpoints.kt" <<EOF
package com.eevdf.capabilities.$PKG

import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.network.Address
import com.eevdf.kernel.network.CoreRouter
import com.eevdf.kernel.network.EndpointHandler
import com.eevdf.kernel.network.Fields

/** What this capability answers. Made at process start, so it only registers here and starts no work. */
class ${CLASS}Endpoints(net: CoreRouter) : CapabilityStart {

    init {
        // {} → {on}
        net.serve(STATE_READ, FILE, EndpointHandler<Fields, Fields> { _ -> Fields.of("on" to true) })
    }

    private companion object {
        const val FILE = "$NAME-endpoints.kt"
        val STATE_READ = Address("$NAME", "state.read")
    }
}
EOF

cat > "$MAIN/$NAME-bindings.kt" <<EOF
package com.eevdf.capabilities.$PKG

import com.eevdf.kernel.eventbus.CapabilityManifest
import com.eevdf.kernel.eventbus.CapabilityStart
import com.eevdf.kernel.network.CoreRouter
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

/** Hands this capability to the app: its manifest, and the part that is made at process start. No other file names it. */
@Module
@InstallIn(SingletonComponent::class)
object ${CLASS}Bindings {
    @Provides
    @IntoSet
    fun provide${CLASS}Manifest(): CapabilityManifest = ${CLASS}Manifest

    @Provides
    @IntoSet
    fun provide${CLASS}Start(endpoints: ${CLASS}Endpoints): CapabilityStart = endpoints

    @Provides
    @Singleton
    fun provide${CLASS}Endpoints(net: CoreRouter): ${CLASS}Endpoints = ${CLASS}Endpoints(net)
}
EOF

cat > "$TEST/$NAME-test.kt" <<EOF
package com.eevdf.capabilities.$PKG

import org.junit.Assert.assertEquals
import org.junit.Test

class ${CLASS}Test {
    @Test fun \`it is known by its folder's name\`() = assertEquals("$NAME", ${CLASS}Manifest.capabilityId)
}
EOF

echo "Made $DIR. Now:"
echo "  1. $MAIN/manifest.kt: what I offer, what I use, where I plug in"
echo "  2. $MAIN/$NAME-endpoints.kt: the code"
echo "  3. In Android Studio: Sync Project with Gradle Files, then build"
