package io.github.mikeyphw.autonexus.autoinput

import java.io.InputStream

/** Bounded metadata-only scan of the original process's own mappings. Never loads a library. */
internal object AiNativeInspection {
    private val reviewed32=setOf("armeabi-v7a","x86")
    private val reviewed64=setOf("arm64-v8a","x86_64")
    const val MAX_MAP_BYTES=1024*1024
    fun abi(abis:Array<String>,is64:Boolean):AiTrace.Outcome =
        if(abis.any { it in (if(is64) reviewed64 else reviewed32) }) AiTrace.Outcome.ABI_PRESENT else AiTrace.Outcome.ABI_UNREVIEWED
    fun mappings(input:InputStream):AiTrace.Outcome {
        // A complete line ending in the library basename is a name-only observation. APK-backed
        // mappings can show only base.apk; absence is deliberately not "library not loaded".
        val line=ByteArray(4096);val buffer=ByteArray(8192);var size=0;var total=0;var clipped=false;var incomplete=false
        val mapLine=Regex("""[0-9a-fA-F]+-[0-9a-fA-F]+ [rwxps-]{4} [0-9a-fA-F]+ [0-9a-fA-F]+:[0-9a-fA-F]+ [0-9]+ +/[^\r\n]+/libautoinput\.so(?: \(deleted\))?""")
        try {
            while(total<MAX_MAP_BYTES) {
                val n=input.read(buffer,0,minOf(buffer.size,MAX_MAP_BYTES-total));if(n<0) return if(incomplete || size!=0 || clipped) AiTrace.Outcome.UNAVAILABLE else AiTrace.Outcome.NOT_OBSERVED
                if(n==0) return AiTrace.Outcome.UNAVAILABLE
                total+=n
                for(i in 0 until n) {
                    if(buffer[i]==10.toByte()) {
                        if(!clipped && mapLine.matches(String(line,0,size,Charsets.US_ASCII))) return AiTrace.Outcome.MAPPED_NAME_ONLY
                        if(clipped) incomplete=true
                        size=0;clipped=false
                    } else if(size<line.size) line[size++]=buffer[i] else clipped=true
                }
            }
        } catch (_:Exception) { return AiTrace.Outcome.UNAVAILABLE }
        return AiTrace.Outcome.UNAVAILABLE
    }
}
