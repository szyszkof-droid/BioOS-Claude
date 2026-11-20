import morfologik.stemming.*;
import morfologik.stemming.polish.PolishStemmer;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Zrzut słownika Morfologik/PoliMorf (BSD 2-clause) do TSV: forma, lemat, znacznik — dane wejściowe do offline'owego budowania leksykonu kulinarnego. */
public class Dump {
    public static void main(String[] a) throws Exception {
        PolishStemmer s = new PolishStemmer();
        try (PrintWriter w = new PrintWriter(new OutputStreamWriter(new FileOutputStream(a[0]), StandardCharsets.UTF_8))) {
            long n = 0;
            for (WordData wd : s) {
                w.print(wd.getWord()); w.print('\t'); w.print(wd.getStem()); w.print('\t'); w.print(wd.getTag()); w.print('\n');
                n++;
            }
            System.err.println("wierszy: " + n);
        }
    }
}
