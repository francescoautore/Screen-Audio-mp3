package it.frenk.audiointerno;

import de.sciss.jump3r.mp3.*;
import de.sciss.jump3r.mpg.Common;
import de.sciss.jump3r.mpg.Interface;
import de.sciss.jump3r.mpg.MPGLib;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class Mp3Writer implements AutoCloseable {
    private static final int FRAMES = 2048;
    private final Lame lame = new Lame();
    private final LameGlobalFlags config;
    private final OutputStream output;
    private final int inputChannels;
    private final int pcmEncoding;
    private final int[] left = new int[FRAMES];
    private final int[] right = new int[FRAMES];
    private final byte[] encoded = new byte[16384];
    private long frameCount;
    private boolean signal;

    // pcmEncoding follows Android's PCM 16-bit (2) and PCM float (4) constants.
    Mp3Writer(OutputStream output, int sampleRate, int channels, int pcmEncoding) throws IOException {
        this.output = output;
        inputChannels = channels;
        this.pcmEncoding = pcmEncoding;
        if (sampleRate <= 0 || channels < 1 || channels > 2 || (pcmEncoding != 2 && pcmEncoding != 4)) {
            throw new IOException("Formato audio non supportato. Prova a registrare la riproduzione.");
        }

        GainAnalysis gain = new GainAnalysis();
        BitStream bits = new BitStream();
        Presets presets = new Presets();
        QuantizePVT tables = new QuantizePVT();
        Quantize quantize = new Quantize();
        VBRTag tags = new VBRTag();
        Version version = new Version();
        ID3Tag id3 = new ID3Tag();
        MPGLib mpg = new MPGLib();
        Interface mpgInterface = new Interface();
        Common mpgCommon = new Common();
        Reservoir reservoir = new Reservoir();
        Takehiro huffman = new Takehiro();

        lame.setModules(gain, bits, presets, tables, quantize, tags, version, id3, mpg);
        bits.setModules(gain, mpg, version, tags);
        id3.setModules(bits, version);
        presets.setModules(lame);
        quantize.setModules(bits, reservoir, tables, huffman);
        tables.setModules(huffman, reservoir, lame.enc.psy);
        reservoir.setModules(bits);
        huffman.setModules(tables);
        tags.setModules(lame, bits, version);
        mpg.setModules(mpgInterface, mpgCommon);
        mpgInterface.setModules(tags, mpgCommon);

        config = lame.lame_init();
        config.in_samplerate = sampleRate;
        config.num_channels = channels;
        config.mode = channels == 1 ? MPEGMode.MONO : MPEGMode.JOINT_STEREO;
        config.brate = channels == 1 ? 128 : 192;
        config.quality = 5;
        config.bWriteVbrTag = false;
        id3.id3tag_init(config);
        config.write_id3tag_automatic = false;
        if (lame.lame_init_params(config) < 0) {
            lame.lame_close(config);
            throw new IOException("Impossibile inizializzare il codificatore MP3.");
        }
    }

    void write(ByteBuffer pcm) throws IOException {
        pcm.order(ByteOrder.nativeOrder());
        int frameSize = (pcmEncoding == 4 ? 4 : 2) * inputChannels;
        if (pcm.remaining() % frameSize != 0) throw new IOException("Blocco audio incompleto.");
        while (pcm.hasRemaining()) {
            int count = Math.min(FRAMES, pcm.remaining() / frameSize);
            for (int i = 0; i < count; i++) {
                left[i] = readSample(pcm);
                right[i] = inputChannels == 2 ? readSample(pcm) : left[i];
                signal |= (left[i] | right[i]) != 0;
            }
            writeEncoded(lame.lame_encode_buffer_int(config, left, right, count, encoded, 0, encoded.length));
            frameCount += count;
        }
    }

    private int readSample(ByteBuffer pcm) {
        if (pcmEncoding == 2) return pcm.getShort() << 16;
        float value = pcm.getFloat();
        return (int)(Math.max(-1f, Math.min(1f, value)) * 2147483647.0);
    }

    boolean hasSignal() { return signal; }

    void finish() throws IOException {
        if (frameCount == 0) throw new IOException("Non è stato acquisito audio.");
        writeEncoded(lame.lame_encode_flush(config, encoded, 0, encoded.length));
        output.flush();
    }

    private void writeEncoded(int count) throws IOException {
        if (count < 0) throw new IOException("Errore di codifica MP3 (" + count + ").");
        if (count > 0) output.write(encoded, 0, count);
    }

    @Override public void close() {
        lame.lame_close(config);
    }
}
