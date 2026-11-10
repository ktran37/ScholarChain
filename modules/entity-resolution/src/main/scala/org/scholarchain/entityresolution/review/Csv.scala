package org.scholarchain.entityresolution.review

import scala.collection.mutable

/** Minimal RFC 4180 CSV: comma separator, double-quote quoting with `""` escape, quoted fields may
  * contain commas, quotes and line breaks, records end with LF or CRLF. A leading UTF-8 BOM is
  * dropped (spreadsheets add it). Malformed quoting is an error, never guessed.
  */
object Csv {

  def parse(input: String): Either[String, Vector[Vector[String]]] = {
    val text = input.stripPrefix("﻿")
    val rows = Vector.newBuilder[Vector[String]]
    val row = mutable.ArrayBuffer.empty[String]
    val field = new StringBuilder
    var i = 0
    var inQuotes = false
    var fieldStarted = false
    var error: Option[String] = None
    def endField(): Unit = { row += field.toString; field.clear(); fieldStarted = false }
    def endRow(): Unit = {
      endField()
      rows += row.toVector
      row.clear()
    }
    while (i < text.length && error.isEmpty) {
      val c = text.charAt(i)
      if (inQuotes) {
        if (c == '"') {
          if (i + 1 < text.length && text.charAt(i + 1) == '"') { field.append('"'); i += 1 }
          else {
            inQuotes = false
            val next = if (i + 1 < text.length) Some(text.charAt(i + 1)) else None
            if (next.exists(n => n != ',' && n != '\n' && n != '\r'))
              error = Some(s"unexpected character after closing quote at offset ${i + 1}")
          }
        } else field.append(c)
      } else if (c == '"') {
        if (fieldStarted) error = Some(s"quote inside an unquoted field at offset $i")
        else { inQuotes = true; fieldStarted = true }
      } else if (c == ',') endField()
      else if (c == '\n') endRow()
      else if (c == '\r') {
        if (i + 1 < text.length && text.charAt(i + 1) == '\n') i += 1; endRow()
      } else { field.append(c); fieldStarted = true }
      i += 1
    }
    if (error.isEmpty && inQuotes) error = Some("unterminated quoted field")
    error match {
      case Some(e) => Left(e)
      case None    =>
        if (fieldStarted || field.nonEmpty || row.nonEmpty) endRow()
        Right(rows.result())
    }
  }

  private def quote(f: String): String =
    if (f.exists(c => c == ',' || c == '"' || c == '\n' || c == '\r'))
      "\"" + f.replace("\"", "\"\"") + "\""
    else f

  def render(rows: Seq[Seq[String]]): String =
    rows.map(_.map(quote).mkString(",")).mkString("", "\n", "\n")
}
