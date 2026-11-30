package uk.community.orion.dm;

/** Post-download action identifiers. Android cannot power the device off, so QUIT closes Orion instead. */
public final class DmPost {
 public static final String NONE = "NONE", EXTRACT = "EXTRACT", SAFETY = "SAFETY", OPEN = "OPEN", QUIT = "QUIT";
 public static final String[] ALL = {NONE, EXTRACT, SAFETY, OPEN, QUIT};
 public static String label(String p) {
  switch (p == null ? "" : p) {
   case EXTRACT: return "Extract archive";
   case SAFETY: return "Safety check (type, hash)";
   case OPEN: return "Tap notification to open";
   case QUIT: return "Close Orion when the queue finishes";
   default: return "Nothing";
  }
 }
}
