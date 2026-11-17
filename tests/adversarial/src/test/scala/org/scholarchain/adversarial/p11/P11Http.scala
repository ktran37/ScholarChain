package org.scholarchain.adversarial.p11

import java.io.ByteArrayOutputStream
import java.net.{InetSocketAddress, Socket}
import java.nio.charset.StandardCharsets

/** P11-WO-02 (test-engineer): a minimal HTTP/1.1 client over a raw socket to 127.0.0.1 only, for
  * request lines and header values that `java.net.http.HttpClient` refuses to build (malformed
  * percent escapes, control characters). Loopback only; it never resolves a host name.
  */
object P11Http {

  /** Sends one request (`Connection: close`) and returns (status, body). Status -1 when the server
    * closed the connection without a status line.
    */
  def raw(
      port: Int,
      method: String,
      target: String,
      headers: Vector[(String, String)] = Vector.empty,
      body: Array[Byte] = Array.emptyByteArray,
      timeoutMs: Int = 20000
  ): (Int, String) = {
    val sock = new Socket()
    try {
      sock.connect(new InetSocketAddress("127.0.0.1", port), timeoutMs)
      sock.setSoTimeout(timeoutMs)
      val head = new StringBuilder
      head ++= s"$method $target HTTP/1.1\r\n"
      head ++= s"Host: 127.0.0.1:$port\r\n"
      head ++= "Connection: close\r\n"
      headers.foreach((k, v) => head ++= s"$k: $v\r\n")
      if (body.nonEmpty || method == "POST") head ++= s"Content-Length: ${body.length}\r\n"
      head ++= "\r\n"
      val out = sock.getOutputStream
      out.write(head.toString.getBytes(StandardCharsets.ISO_8859_1))
      out.write(body)
      out.flush()
      val in = sock.getInputStream
      val buf = new ByteArrayOutputStream()
      val chunk = new Array[Byte](8192)
      var n = 0
      while ({
        n =
          try in.read(chunk)
          catch { case _: java.net.SocketException => -1 }
        n >= 0
      }) buf.write(chunk, 0, n)
      val text = new String(buf.toByteArray, StandardCharsets.ISO_8859_1)
      val status =
        if (text.startsWith("HTTP/1.1 ") && text.length >= 12)
          text.substring(9, 12).toIntOption.getOrElse(-1)
        else -1
      val bodyStart = text.indexOf("\r\n\r\n")
      val b = if (bodyStart < 0) "" else text.substring(bodyStart + 4)
      (status, new String(b.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8))
    } finally sock.close()
  }

  /** The response headers block of a raw exchange (for header-reflection checks). */
  def rawHead(
      port: Int,
      method: String,
      target: String,
      headers: Vector[(String, String)]
  ): String = {
    val sock = new Socket()
    try {
      sock.connect(new InetSocketAddress("127.0.0.1", port), 20000)
      sock.setSoTimeout(20000)
      val head = new StringBuilder
      head ++= s"$method $target HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nConnection: close\r\n"
      headers.foreach((k, v) => head ++= s"$k: $v\r\n")
      head ++= "\r\n"
      sock.getOutputStream.write(head.toString.getBytes(StandardCharsets.ISO_8859_1))
      sock.getOutputStream.flush()
      val all = sock.getInputStream.readAllBytes()
      val text = new String(all, StandardCharsets.ISO_8859_1)
      val i = text.indexOf("\r\n\r\n")
      if (i < 0) text else text.substring(0, i)
    } finally sock.close()
  }
}
