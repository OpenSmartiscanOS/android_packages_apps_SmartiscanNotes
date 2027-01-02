/* SPDX-License-Identifier: Apache-2.0 */
package org.smartiscan.notes.backup
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
class BackupException(val code: String, cause: Throwable? = null) : IOException(code, cause)
fun ensure(ok: Boolean, code: String) { if (!ok) throw BackupException(code) }
object Json {
    const val MAX_BYTES = 1024 * 1024
    fun text(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: java.nio.charset.CharacterCodingException) { throw BackupException("UTF8", e) }
    fun parse(bytes: ByteArray): Any? {
        ensure(bytes.size <= MAX_BYTES, "JSON_SIZE")
        val p = Parser(text(bytes)); val value = p.value(0); p.ws()
        ensure(p.pos == p.s.length, "JSON_TRAILING"); return value
    }
    fun encode(value: Any?): ByteArray = stringify(value).toByteArray(Charsets.UTF_8).also { ensure(it.size <= MAX_BYTES, "JSON_SIZE") }
    fun stringify(value: Any?): String = when(value) {
        null -> "null"
        is String -> buildString {
            append('"')
            for (c in value) when(c) {
                '"' -> append("\\\""); '\\' -> append("\\\\"); '\n' -> append("\\n")
                '\r' -> append("\\r"); '\t' -> append("\\t")
                else -> if(c < ' ') append("\\u%04x".format(c.code)) else append(c)
            }
            append('"')
        }
        is Boolean, is Int, is Long -> value.toString()
        is Map<*, *> -> value.entries.sortedBy { it.key.toString() }.joinToString(",", "{", "}") {
            ensure(it.key is String, "JSON_KEY"); stringify(it.key) + ":" + stringify(it.value)
        }
        is List<*> -> value.joinToString(",", "[", "]") { stringify(it) }
        else -> throw BackupException("JSON_TYPE")
    }
    private class Parser(val s: String) {
        var pos=0; var nodes=0
        fun ws() { while(pos<s.length && s[pos] in " \t\r\n") pos++ }
        fun value(depth: Int): Any? {
            ensure(depth <= 16 && ++nodes <= 20000, "JSON_COMPLEXITY"); ws(); ensure(pos<s.length,"JSON_EOF")
            return when(s[pos]) {
                '"' -> string()
                '{' -> {
                    pos++; ws(); val m=linkedMapOf<String, Any?>()
                    if(take('}')) m else {
                        do { ws(); ensure(pos<s.length && s[pos]=='"',"JSON_KEY")
                            val k=string(); ensure(!m.containsKey(k),"JSON_DUPLICATE"); ws()
                            ensure(take(':'),"JSON_COLON"); m[k]=value(depth+1); ws()
                        } while(take(','))
                        ensure(take('}'),"JSON_OBJECT"); m
                    }
                }
                '[' -> { pos++; ws(); val a=mutableListOf<Any?>()
                    if(take(']')) a else { do { a.add(value(depth+1)); ws() } while(take(','))
                        ensure(take(']'),"JSON_ARRAY"); a }
                }
                't' -> literal("true",true); 'f' -> literal("false",false); 'n' -> literal("null",null)
                else -> { val start=pos; take('-'); ensure(pos<s.length && s[pos] in '0'..'9',"JSON_NUMBER")
                    if(s[pos]=='0') pos++ else while(pos<s.length && s[pos] in '0'..'9') pos++
                    s.substring(start,pos).toLongOrNull() ?: throw BackupException("JSON_NUMBER") }
            }
        }
        fun take(c: Char): Boolean = if(pos<s.length && s[pos]==c) { pos++; true } else false
        fun literal(word: String,v: Any?): Any? { ensure(s.startsWith(word,pos),"JSON_LITERAL"); pos+=word.length; return v }
        fun string(): String {
            ensure(take('"'),"JSON_STRING"); val b=StringBuilder()
            while(pos<s.length) {
                val c=s[pos++]
                if(c=='"') { ensure(validUnicode(b),"JSON_UNICODE"); return b.toString() }
                ensure(c>=' ',"JSON_CONTROL")
                if(c!='\\') b.append(c) else {
                    ensure(pos<s.length,"JSON_ESCAPE")
                    when(val e=s[pos++]) {
                        '"','\\','/' -> b.append(e); 'b' -> b.append('\b'); 'f' -> b.append(12.toChar())
                        'n' -> b.append('\n'); 'r' -> b.append('\r'); 't' -> b.append('\t')
                        'u' -> { ensure(pos+4<=s.length,"JSON_ESCAPE")
                            val n=s.substring(pos,pos+4).toIntOrNull(16) ?: throw BackupException("JSON_ESCAPE")
                            b.append(n.toChar()); pos+=4 }
                        else -> throw BackupException("JSON_ESCAPE")
                    }
                }
                ensure(b.length<=262144,"JSON_STRING_SIZE")
            }
            throw BackupException("JSON_EOF")
        }
        fun validUnicode(s: CharSequence): Boolean {
            var i=0
            while(i<s.length) { val c=s[i++]; if(c.isHighSurrogate()) {
                if(i==s.length || !s[i++].isLowSurrogate()) return false
            } else if(c.isLowSurrogate()) return false }
            return true
        }
    }
}
fun Any?.obj(): Map<String, Any?> {
    ensure(this is Map<*, *> && this.keys.all { it is String },"SCHEMA_OBJECT")
    @Suppress("UNCHECKED_CAST") return this as Map<String, Any?>
}
fun Map<String, Any?>.str(k: String): String = this[k] as? String ?: throw BackupException("SCHEMA_STRING")
fun Map<String, Any?>.num(k: String): Long = (this[k] as? Number)?.toLong() ?: throw BackupException("SCHEMA_NUMBER")
fun Map<String, Any?>.list(k: String): List<Any?> = this[k] as? List<*> ?: throw BackupException("SCHEMA_LIST")
