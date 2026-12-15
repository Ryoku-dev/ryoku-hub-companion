package dev.ryoku.hub.ui

internal sealed interface MessageBlock {
    data class Body(val text:String,val level:Int=0,val marker:String="",val indent:Int=0,val quote:Boolean=false):MessageBlock
    data class Code(val language:String,val text:String):MessageBlock
    data class Table(val rows:List<List<String>>):MessageBlock
}

private val fence=Regex(""" {0,3}(`{3,}|~{3,})\s*([a-zA-Z0-9_+#.-]*)(?:\s+.*)?""")
private val heading=Regex(""" {0,3}(#{1,6})\s+(.+)""")
private val bullet=Regex("""(\s*)([-+*]|\d{1,9}[.)])\s+(.+)""")
private val divider=Regex(""":?-{3,}:?""")

private fun cells(line:String):List<String> {
    val content=line.trim().removePrefix("|").removeSuffix("|")
    val result=mutableListOf<String>()
    var start=0
    var code=false
    fun add(end:Int) { result.add(content.substring(start,end).trim().replace("\\|","|")) }
    for (i in content.indices) {
        if (i>0 && content[i-1]=='\\') continue
        if (content[i]=='`') code=!code
        if (!code && content[i]=='|') {
            add(i)
            start=i+1
        }
    }
    add(content.length)
    return result
}

internal fun messageBlocks(text:String):List<MessageBlock> = buildList {
    val lines=text.lines()
    val paragraph=mutableListOf<String>()
    fun flush() {
        if (paragraph.isNotEmpty()) add(MessageBlock.Body(paragraph.joinToString("\n")))
        paragraph.clear()
    }
    var i=0
    var remainingCells=240
    while (i<lines.size) {
        if (size>=160) {
            flush()
            add(MessageBlock.Body(lines.subList(i,lines.size).joinToString("\n")))
            break
        }
        val line=lines[i++]
        if (line.isBlank()) { flush(); continue }
        val opener=fence.matchEntire(line)
        if (opener!=null) {
            flush()
            val (mark,language)=opener.destructured
            val start=i
            while (i<lines.size) {
                val end=lines[i].trim()
                if (end.length>=mark.length && end.all { it==mark.first() }) break
                i++
            }
            add(MessageBlock.Code(language,lines.subList(start,i).joinToString("\n")))
            if (i<lines.size) i++
            continue
        }
        if ('|' in line && i<lines.size && '|' in lines[i] && remainingCells>0) {
            val columns=cells(lines[i])
            if (columns.size in 2..minOf(10,remainingCells) && columns.all { divider.matches(it) }) {
                val header=cells(line)
                if (header.size==columns.size) {
                    flush()
                    i++
                    val rows=mutableListOf(header)
                    remainingCells-=header.size
                    while (i<lines.size && '|' in lines[i] && remainingCells>=header.size) {
                        val row=cells(lines[i])
                        if (row.size!=header.size) break
                        rows.add(row)
                        remainingCells-=row.size
                        i++
                    }
                    add(MessageBlock.Table(rows))
                    continue
                }
            }
        }
        val title=heading.matchEntire(line)
        val item=bullet.matchEntire(line)
        when {
            title!=null -> { flush(); add(MessageBlock.Body(title.groupValues[2],level=title.groupValues[1].length)) }
            item!=null -> {
                flush()
                val (space,mark,body)=item.destructured
                add(MessageBlock.Body(body,marker=if (mark.length==1) "•" else mark,indent=space.length.coerceAtMost(8)))
            }
            line.trimStart().startsWith(">") -> {
                flush()
                add(MessageBlock.Body(line.trimStart().drop(1).trimStart(),quote=true))
            }
            else -> paragraph.add(line)
        }
    }
    flush()
}

private val web=Regex("""https://[A-Za-z0-9](?:[A-Za-z0-9.-]{0,251}[A-Za-z0-9])?(?::\d{1,5})?(?:[/?#][^\s<>"\\]*)?""")
internal fun webLink(url:String) = url.length<=4096 && web.matches(url) &&
    url.none { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }
