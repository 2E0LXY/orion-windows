package uk.community.orion.dm;

import android.media.*;
import java.io.*;
import java.nio.ByteBuffer;

/** Container-level merge (no re-encoding) using the platform MediaExtractor/MediaMuxer. */
public final class Muxer {
 /** Combines the video track of {@code video} with the audio track of {@code audio} into an MP4. */
 public static void merge(File video, File audio, File out) throws IOException {
  MediaExtractor v = new MediaExtractor(), a = new MediaExtractor();
  MediaMuxer m = null; boolean started = false;
  try {
   v.setDataSource(video.getPath()); a.setDataSource(audio.getPath());
   int vt = track(v, "video/"), at = track(a, "audio/");
   if (vt < 0) throw new IOException("No video track found");
   if (at < 0) throw new IOException("No audio track found");
   m = new MediaMuxer(out.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
   int mv = m.addTrack(v.getTrackFormat(vt)), ma = m.addTrack(a.getTrackFormat(at));
   v.selectTrack(vt); a.selectTrack(at);
   m.start(); started = true;
   copy(v, m, mv); copy(a, m, ma);
  } catch (RuntimeException e) { throw new IOException("Merge failed: " + e.getMessage(), e); }
  finally {
   try { if (m != null) { if (started) m.stop(); m.release(); } } catch (RuntimeException ignored) { }
   v.release(); a.release();
  }
 }

 /** Rewrites a single TS/fMP4 file as a plain MP4 so every player can seek it. */
 public static void remux(File in, File out) throws IOException {
  MediaExtractor x = new MediaExtractor(); MediaMuxer m = null; boolean started = false;
  try {
   x.setDataSource(in.getPath());
   m = new MediaMuxer(out.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
   int[] map = new int[x.getTrackCount()]; int added = 0;
   for (int i = 0; i < map.length; i++) {
    String mime = x.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
    if (mime != null && (mime.startsWith("video/") || mime.startsWith("audio/"))) { map[i] = m.addTrack(x.getTrackFormat(i)); x.selectTrack(i); added++; } else map[i] = -1;
   }
   if (added == 0) throw new IOException("Nothing to remux");
   m.start(); started = true;
   ByteBuffer buf = ByteBuffer.allocate(2 << 20); MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
   while (true) {
    int ti = x.getSampleTrackIndex(); if (ti < 0) break;
    buf.clear(); int size = x.readSampleData(buf, 0); if (size < 0) break;
    bi.set(0, size, x.getSampleTime(), x.getSampleFlags());
    if (map[ti] >= 0) m.writeSampleData(map[ti], buf, bi);
    x.advance();
   }
  } catch (RuntimeException e) { throw new IOException("Remux failed: " + e.getMessage(), e); }
  finally { try { if (m != null) { if (started) m.stop(); m.release(); } } catch (RuntimeException ignored) { } x.release(); }
 }

 private static int track(MediaExtractor e, String prefix) {
  for (int i = 0; i < e.getTrackCount(); i++) { String mime = e.getTrackFormat(i).getString(MediaFormat.KEY_MIME); if (mime != null && mime.startsWith(prefix)) return i; }
  return -1;
 }

 private static void copy(MediaExtractor e, MediaMuxer m, int dst) {
  ByteBuffer buf = ByteBuffer.allocate(2 << 20); MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
  while (true) {
   buf.clear(); int size = e.readSampleData(buf, 0); if (size < 0) break;
   bi.set(0, size, e.getSampleTime(), e.getSampleFlags());
   m.writeSampleData(dst, buf, bi); e.advance();
  }
 }
}
