import SwiftUI
import UniformTypeIdentifiers
import AVFoundation

// MARK: - Host integration

/// Minimal host contract for the Vital AUv3 parameter/sample bridge.
///
/// Replace the implementation in your app with the object that already owns
/// your Vital AUv3 parameter tree and native sample-loader bridge.
@MainActor
protocol HyperpopVitalEngine: AnyObject {
    func setParameter(_ id: String, value: Float)
    func setIntParameter(_ id: String, value: Int)
    func setBoolParameter(_ id: String, value: Bool)
    func setModulation(source: String, destination: String, amount: Float)
    func loadSamples(_ samples: [Float], sampleRate: Int, name: String) -> Bool
}

struct HyperpopParameterStore {
    weak var engine: HyperpopVitalEngine?

    func setF(_ id: String, _ value: Float) {
        engine?.setParameter(id, value: value)
    }

    func setI(_ id: String, _ value: Int) {
        engine?.setIntParameter(id, value: value)
    }

    func setB(_ id: String, _ value: Bool) {
        engine?.setBoolParameter(id, value: value)
    }

    func setModAmount(_ source: String, _ destination: String, _ amount: Float) {
        engine?.setModulation(source: source, destination: destination, amount: amount)
    }
}

// MARK: - Main view

struct HyperpopWarpAndNoiseView: View {
    @ObservedObject var state: HyperpopWarpAndNoiseState

    var body: some View {
        ScrollView {
            VStack(spacing: 7) {
                WarpBlock(state: state)
                NoiseBlock(state: state)
            }
            .padding(7)
        }
        .background(Color.black)
        .task(id: state.noiseIndex) {
            await state.loadSelectedNoise()
        }
        .fileImporter(
            isPresented: $state.showingFileImporter,
            allowedContentTypes: [.wav, .audio],
            allowsMultipleSelection: false
        ) { result in
            Task {
                await state.importWAV(result)
            }
        }
    }
}

// MARK: - State

@MainActor
final class HyperpopWarpAndNoiseState: ObservableObject {
    let engine: HyperpopVitalEngine

    @Published var noiseIndex = 0
    @Published var busy = false
    @Published var status = "SMP READY"
    @Published var showingFileImporter = false

    @Published var sampleName = ""
    @Published var sampleDisplay: [Float] = []
    @Published var parameterValues: [String: Float] = [:]
    @Published var boolValues: [String: Bool] = [:]

    init(engine: HyperpopVitalEngine) {
        self.engine = engine
    }

    func setF(_ id: String, _ value: Float) {
        engine.setParameter(id, value: value)
    }

    func setI(_ id: String, _ value: Int) {
        engine.setIntParameter(id, value: value)
    }

    func setB(_ id: String, _ value: Bool) {
        engine.setBoolParameter(id, value: value)
    }

    func setModAmount(_ source: String, _ destination: String, _ amount: Float) {
        engine.setModulation(source: source, destination: destination, amount: amount)
    }

    func loadSelectedNoise() async {
        guard noisePresets.indices.contains(noiseIndex) else { return }

        busy = true
        let preset = noisePresets[noiseIndex]
        status = "SYNTHESIZING \(preset.name.uppercased())…"

        let data = await Task.detached(priority: .userInitiated) {
            noiseBuffer(kind: preset.kind)
        }.value

        var loaded = false

        for _ in 0..<24 where !loaded {
            loaded = engine.loadSamples(data, sampleRate: 44_100, name: preset.name)
            if !loaded {
                try? await Task.sleep(for: .milliseconds(250))
            }
        }

        if loaded {
            sampleName = preset.name
            sampleDisplay = downsampleDisplay(data, count: 256)
            engine.setParameter("sample_on", value: 1.0)
            engine.setBoolParameter("sample_loop", value: true)
            status = "LOADED · \(data.count) SAMPLES"
        } else {
            status = "SAMPLE LOAD FAILED · CHECK NATIVE BRIDGE"
        }

        busy = false
    }

    func importWAV(_ result: Result<[URL], Error>) async {
        guard let url = try? result.get().first else {
            status = "IMPORT CANCELLED"
            return
        }

        busy = true
        status = "IMPORTING WAV…"

        guard url.startAccessingSecurityScopedResource() else {
            status = "WAV ACCESS DENIED"
            busy = false
            return
        }
        defer { url.stopAccessingSecurityScopedResource() }

        do {
            let parsed = try await Task.detached(priority: .userInitiated) {
                try parseWAVMono(url: url)
            }.value

            var loaded = false

            for _ in 0..<12 where !loaded {
                loaded = engine.loadSamples(
                    parsed.samples,
                    sampleRate: parsed.sampleRate,
                    name: "Imported WAV"
                )

                if !loaded {
                    try? await Task.sleep(for: .milliseconds(250))
                }
            }

            if loaded {
                sampleName = "Imported WAV"
                sampleDisplay = downsampleDisplay(parsed.samples, count: 256)
                engine.setParameter("sample_on", value: 1.0)
                engine.setBoolParameter("sample_loop", value: true)
                status = "IMPORTED · \(parsed.samples.count) SAMPLES"
            } else {
                status = "NATIVE SAMPLE LOAD FAILED"
            }
        } catch {
            status = "UNSUPPORTED / INVALID WAV"
        }

        busy = false
    }
}

// MARK: - Warp

private struct WarpBlock: View {
    @ObservedObject var state: HyperpopWarpAndNoiseState

    var body: some View {
        VStack(spacing: 8) {
            Text("SERUM WARP & FM")
                .font(.system(size: 12, weight: .black))
                .frame(maxWidth: .infinity, alignment: .leading)

            HStack(spacing: 8) {
                WarpOscillator(index: 1, state: state)
                WarpOscillator(index: 2, state: state)
            }

            HStack(spacing: 6) {
                Button("ENV 2 → FM 1") {
                    state.setI("osc_1_distortion_type", 7)
                    state.setModAmount(
                        "env_2",
                        "osc_1_distortion_amount",
                        0.65
                    )
                }
                .buttonStyle(HyperpopChipStyle())

                Button("LFO 1 → FM 1") {
                    state.setI("osc_1_distortion_type", 7)
                    state.setModAmount(
                        "lfo_1",
                        "osc_1_distortion_amount",
                        0.65
                    )
                }
                .buttonStyle(HyperpopChipStyle())
            }
        }
        .padding(9)
        .background(Color(white: 0.08))
        .clipShape(RoundedRectangle(cornerRadius: 4))
    }
}

private struct WarpOscillator: View {
    let index: Int
    @ObservedObject var state: HyperpopWarpAndNoiseState

    private var prefix: String {
        "osc_\(index)_distortion"
    }

    private var modes: [String] {
        warpModes(oscillator: index)
    }

    private var distortionType: Int {
        stateInt("\(prefix)_type", defaultValue: 0)
    }

    private var morphType: Int {
        stateInt("osc_\(index)_spectral_morph_type", defaultValue: 0)
    }

    private var selectedIndex: Int {
        if morphType == 9 { return 10 }
        return min(max(distortionType - 1, 0), 9)
    }

    var body: some View {
        VStack(spacing: 6) {
            Text("OSC \(index)")
                .font(.system(size: 10, weight: .bold))
                .frame(maxWidth: .infinity, alignment: .leading)

            Menu {
                ForEach(Array(modes.enumerated()), id: \.offset) { i, mode in
                    Button(mode) {
                        if i == 10 {
                            state.setI("\(prefix)_type", 0)
                            state.setI(
                                "osc_\(index)_spectral_morph_type",
                                9
                            )
                        } else {
                            state.setI("\(prefix)_type", i + 1)
                            state.setI(
                                "osc_\(index)_spectral_morph_type",
                                0
                            )
                        }
                    }
                }
            } label: {
                HStack {
                    Text(modes[selectedIndex])
                        .font(.system(size: 9, weight: .semibold))
                        .lineLimit(1)
                    Spacer()
                    Text("▾")
                }
                .padding(.horizontal, 8)
                .padding(.vertical, 8)
                .frame(maxWidth: .infinity)
                .background(Color(white: 0.12))
            }

            HStack(spacing: 12) {
                VitalKnob(
                    title: "WARP",
                    value: parameterFloat(
                        "\(prefix)_amount",
                        defaultValue: 0
                    ),
                    size: 48
                ) { value in
                    state.setF("\(prefix)_amount", value)
                }

                if index == 1 {
                    VitalKnob(
                        title: "SPREAD",
                        value: parameterFloat(
                            "osc_1_distortion_spread",
                            defaultValue: 0.5
                        ),
                        size: 48
                    ) { value in
                        state.setF("osc_1_distortion_spread", value)
                    }
                }
            }
        }
        .padding(8)
        .frame(maxWidth: .infinity)
        .background(Color(white: 0.12))
    }

    // These two accessors deliberately remain host-side so this file does not
    // invent a new parameter-storage model for the AUv3.
    private func parameterFloat(_ id: String, defaultValue: Float) -> Float {
        stateValue(id, defaultValue: defaultValue)
    }

    private func stateInt(_ id: String, defaultValue: Int) -> Int {
        stateIntValue(id, defaultValue: defaultValue)
    }

    private func stateValue(_ id: String, defaultValue: Float) -> Float {
        state.parameterValues[id] ?? defaultValue
    }

    private func stateIntValue(_ id: String, defaultValue: Int) -> Int {
        Int(state.parameterValues[id] ?? Float(defaultValue))
    }
}

// MARK: - Noise

private struct NoiseBlock: View {
    @ObservedObject var state: HyperpopWarpAndNoiseState

    private var selected: NoisePreset {
        noisePresets[min(max(state.noiseIndex, 0), noisePresets.count - 1)]
    }

    var body: some View {
        VStack(spacing: 8) {
            HStack {
                Text("SERUM NOISE OSCILLATOR")
                    .font(.system(size: 12, weight: .black))
                Spacer()
                Text(selected.bank)
                    .font(.system(size: 8, weight: .bold))
            }

            HStack(spacing: 5) {
                Button("‹") {
                    state.noiseIndex =
                        (state.noiseIndex - 1 + noisePresets.count)
                        % noisePresets.count
                }
                .buttonStyle(HyperpopChipStyle())

                Menu {
                    ForEach(Array(noisePresets.enumerated()), id: \.offset) { i, preset in
                        Button("\(preset.bank)  ·  \(preset.name)") {
                            state.noiseIndex = i
                        }
                    }
                } label: {
                    HStack {
                        Text(selected.name)
                            .font(.system(size: 11, weight: .bold))
                        Spacer()
                        Text("⌄")
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 8)
                    .frame(maxWidth: .infinity)
                    .background(Color(white: 0.12))
                }

                Button("›") {
                    state.noiseIndex =
                        (state.noiseIndex + 1) % noisePresets.count
                }
                .buttonStyle(HyperpopChipStyle())

                Button("IMPORT .WAV") {
                    state.showingFileImporter = true
                }
                .buttonStyle(HyperpopChipStyle())
            }

            HStack(spacing: 8) {
                NoiseKnob(
                    label: "PHASE",
                    value: parameterFloat("sample_phase", 0),
                    color: .cyan
                ) { state.setF("sample_phase", $0) }

                NoiseKnob(
                    label: "PITCH",
                    value: ((parameterFloat("sample_transpose", 0) + 48) / 96)
                        .clamped(to: 0...1),
                    color: .yellow
                ) {
                    state.setF("sample_transpose", $0 * 96 - 48)
                }

                NoiseKnob(
                    label: "FINE",
                    value: ((parameterFloat("sample_tune", 0) + 1) / 2)
                        .clamped(to: 0...1),
                    color: .mint
                ) {
                    state.setF("sample_tune", $0 * 2 - 1)
                }

                // Vital UI: 0.5 is visual center; the engine maps
                // 0.5 -> 0.0 through sample_pan.
                NoiseKnob(
                    label: "PAN",
                    value: parameterFloat("sample_pan", 0.5)
                        .clamped(to: 0...1),
                    color: .cyan
                ) {
                    state.setF("sample_pan", $0)
                    state.setF("sample_pan", $0 * 2 - 1)
                }

                NoiseKnob(
                    label: "LEVEL",
                    value: parameterFloat("sample_level", 0.7071),
                    color: .yellow
                ) {
                    state.setF("sample_level", $0)
                }
            }

            HStack(spacing: 5) {
                NoiseToggle(
                    title: "LOOP",
                    selected: boolParameter("sample_loop", true)
                ) {
                    state.setB("sample_loop", true)
                }

                NoiseToggle(
                    title: "ONE-SHOT",
                    selected: !boolParameter("sample_loop", true)
                ) {
                    state.setB("sample_loop", false)
                }

                NoiseToggle(
                    title: "KEYTRACK",
                    selected: boolParameter("sample_keytrack", true)
                ) {
                    state.setB(
                        "sample_keytrack",
                        !boolParameter("sample_keytrack", true)
                    )
                }

                NoiseToggle(
                    title: "RND PHASE",
                    selected: boolParameter("sample_random_phase", false)
                ) {
                    state.setB(
                        "sample_random_phase",
                        !boolParameter("sample_random_phase", false)
                    )
                }
            }

            HStack(spacing: 5) {
                Text("ROUTE")
                    .font(.system(size: 8, weight: .bold))

                ForEach(
                    [
                        ("F1", 0),
                        ("F2", 1),
                        ("F1+2", 2),
                        ("DIR", 4)
                    ],
                    id: \.1
                ) { route in
                    Button(route.0) {
                        state.setI("sample_destination", route.1)
                    }
                    .buttonStyle(
                        HyperpopChipStyle(
                            selected:
                                intParameter(
                                    "sample_destination",
                                    0
                                ) == route.1
                        )
                    )
                }

                Button(
                    boolParameter("sample_on", false)
                        ? "SMP ON"
                        : "SMP OFF"
                ) {
                    state.setB(
                        "sample_on",
                        !boolParameter("sample_on", false)
                    )
                }
                .buttonStyle(
                    HyperpopChipStyle(
                        selected: boolParameter("sample_on", false)
                    )
                )
            }

            Text(state.busy ? "LOADING…" : state.status)
                .font(.system(size: 8, weight: .medium))
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(9)
        .background(Color(white: 0.08))
        .clipShape(RoundedRectangle(cornerRadius: 4))
    }

    private func parameterFloat(_ id: String, _ fallback: Float) -> Float {
        state.parameterValues[id] ?? fallback
    }

    private func boolParameter(_ id: String, _ fallback: Bool) -> Bool {
        (state.boolValues[id] ?? fallback)
    }

    private func intParameter(_ id: String, _ fallback: Int) -> Int {
        Int(state.parameterValues[id] ?? Float(fallback))
    }
}

private struct NoiseKnob: View {
    let label: String
    let value: Float
    let color: Color
    let onChange: (Float) -> Void

    var body: some View {
        VitalKnob(
            title: label,
            value: value.clamped(to: 0...1),
            size: 42,
            tint: color,
            onChange: onChange
        )
    }
}

private struct NoiseToggle: View {
    let title: String
    let selected: Bool
    let action: () -> Void

    var body: some View {
        Button(title, action: action)
            .buttonStyle(HyperpopChipStyle(selected: selected))
            .frame(maxWidth: .infinity)
    }
}

// MARK: - Reusable controls

private struct VitalKnob: View {
    let title: String
    let value: Float
    var size: CGFloat
    var tint: Color = .cyan
    let onChange: (Float) -> Void

    @State private var startValue: Float?

    var body: some View {
        VStack(spacing: 3) {
            ZStack {
                Circle()
                    .stroke(Color(white: 0.24), lineWidth: 4)

                Circle()
                    .trim(
                        from: 0,
                        to: CGFloat(
                            max(0, min(1, (value + 0.00001)))
                        )
                    )
                    .stroke(
                        tint,
                        style: StrokeStyle(
                            lineWidth: 4,
                            lineCap: .round
                        )
                    )
                    .rotationEffect(.degrees(-135))
                    .animation(.none, value: value)

                Text("\(Int(value * 100))")
                    .font(.system(size: 8, weight: .semibold))
                    .monospacedDigit()
            }
            .frame(width: size, height: size)
            .contentShape(Circle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { gesture in
                        if startValue == nil {
                            startValue = value
                        }

                        let delta = Float(-gesture.translation.height / 140)
                        onChange(
                            (startValue! + delta)
                                .clamped(to: 0...1)
                        )
                    }
                    .onEnded { _ in
                        startValue = nil
                    }
            )

            Text(title)
                .font(.system(size: 7, weight: .medium))
        }
    }
}

private struct HyperpopChipStyle: ButtonStyle {
    var selected = false

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 8, weight: .semibold))
            .lineLimit(1)
            .minimumScaleFactor(0.7)
            .padding(.horizontal, 7)
            .padding(.vertical, 7)
            .frame(maxWidth: .infinity)
            .background(
                RoundedRectangle(cornerRadius: 3)
                    .fill(
                        selected
                            ? Color.cyan.opacity(0.18)
                            : Color(white: 0.12)
                    )
            )
            .overlay(
                RoundedRectangle(cornerRadius: 3)
                    .stroke(
                        selected ? Color.cyan : Color.clear,
                        lineWidth: 1
                    )
            )
            .opacity(configuration.isPressed ? 0.7 : 1)
    }
}

// MARK: - Presets and DSP

private struct NoisePreset: Hashable {
    let bank: String
    let name: String
    let kind: Int
}

private let noisePresets: [NoisePreset] = [
    NoisePreset(bank: "DIGITAL", name: "White", kind: 0),
    NoisePreset(bank: "DIGITAL", name: "Pink", kind: 1),
    NoisePreset(bank: "DIGITAL", name: "Brown", kind: 2),
    NoisePreset(bank: "DIGITAL", name: "BrightWhite", kind: 3),
    NoisePreset(bank: "DIGITAL", name: "BitCrush", kind: 4),
    NoisePreset(bank: "DIGITAL", name: "SampleHold", kind: 5),
    NoisePreset(bank: "DIGITAL", name: "PulseGrit", kind: 6),
    NoisePreset(bank: "DIGITAL", name: "CombFizz", kind: 7),
    NoisePreset(bank: "ANALOG", name: "Air Can", kind: 8),
    NoisePreset(bank: "ANALOG", name: "Tape Hiss", kind: 9),
    NoisePreset(bank: "ANALOG", name: "AC Hum", kind: 10),
    NoisePreset(bank: "ANALOG", name: "AlphaNz", kind: 11),
    NoisePreset(bank: "ANALOG", name: "J60 Noise", kind: 12),
    NoisePreset(bank: "ANALOG", name: "J106 ChorusNz", kind: 13),
    NoisePreset(bank: "ANALOG", name: "MG White", kind: 14),
    NoisePreset(bank: "ANALOG", name: "Vinyl Crackle", kind: 15)
]

private func warpModes(oscillator: Int) -> [String] {
    [
        "Sync",
        "Formant",
        "Quantize",
        "Bend",
        "Squeeze",
        "Pulse Width",
        "FM <- OSC \(oscillator == 1 ? 2 : 1)",
        "FM <- OSC 3",
        "FM <- SMP",
        "RM <- OSC \(oscillator == 1 ? 2 : 1)",
        "Phase Disperse"
    ]
}

private func noiseBuffer(
    kind: Int,
    seconds: Int = 5,
    sampleRate: Int = 44_100
) -> [Float] {
    let n = seconds * sampleRate
    var out = [Float](repeating: 0, count: n)

    var rng = SeededRandom(seed: UInt64(0x51A7 + kind * 7919))
    var pink0: Float = 0
    var pink1: Float = 0
    var pink2: Float = 0
    var brown: Float = 0
    var held: Float = 0
    var last: Float = 0
    var humPhase = 0.0
    var comb = [Float](repeating: 0, count: 97)
    var combPos = 0

    for i in 0..<n {
        let w = rng.nextFloat() * 2 - 1
        let t = Float(i) / Float(sampleRate)

        let v: Float

        switch kind {
        case 1:
            pink0 = 0.99765 * pink0 + w * 0.099046
            pink1 = 0.96300 * pink1 + w * 0.2965164
            pink2 = 0.57000 * pink2 + w * 1.0526913
            v = pink0 + pink1 + pink2 + w * 0.1848

        case 2:
            brown = (brown + 0.025 * w) / 1.025
            v = brown * 3.8

        case 3:
            if i % 2 == 0 {
                v = w * 0.9
            } else {
                v = last
                last = w
            }

        case 4:
            v = Float(Int(w * 7) / 7)

        case 5:
            if i % 96 == 0 {
                held = w
            }
            v = held

        case 6:
            v = (i % 220) < 14 ? w : w * 0.12

        case 7:
            let delayed = comb[combPos]
            let x = w - delayed * 0.82
            comb[combPos] = w
            combPos = (combPos + 1) % comb.count
            v = x

        case 8:
            v = w * 0.45
                + Float(sin(2.0 * .pi * 9200.0 * Double(t))) * 0.06

        case 9:
            pink0 = 0.985 * pink0 + w * 0.12
            v = pink0 + w * 0.06

        case 10:
            humPhase += 2.0 * .pi * 60.0 / Double(sampleRate)
            v =
                Float(sin(humPhase)) * 0.35
                + Float(sin(humPhase * 2.0)) * 0.12
                + w * 0.08

        case 11:
            pink0 = 0.99765 * pink0 + w * 0.099
            pink1 = 0.963 * pink1 + w * 0.296
            v = (pink0 + pink1 + w * 0.18) * 0.75

        case 12:
            let hiss = w * 0.5
            v =
                hiss
                + Float(sin(2.0 * .pi * 13700.0 * Double(t))) * 0.08

        case 13:
            let chorus = Float(
                sin(
                    2.0 * .pi
                    * (
                        0.22
                        + 0.03
                        * sin(2.0 * .pi * 0.3 * Double(t))
                    )
                    * Double(t)
                )
            )
            v = w * 0.38 + chorus * 0.08

        case 14:
            pink0 = 0.99765 * pink0 + w * 0.099
            pink1 = 0.963 * pink1 + w * 0.296
            pink2 = 0.57 * pink2 + w * 1.052
            v = (pink0 + pink1 + pink2 + w * 0.1848) * 0.9

        case 15:
            let crack =
                rng.nextFloat() > 0.9988
                ? rng.nextFloat() * 2 - 1
                : 0
            v = w * 0.16 + crack

        default:
            v = w
        }

        out[i] = v
        last = w
    }

    var peak: Float = 0
    for x in out {
        peak = max(peak, abs(x))
    }

    let gain: Float = peak > 0.00001 ? 0.92 / peak : 1

    for i in out.indices {
        out[i] *= gain
    }

    let xf = min(sampleRate * 30 / 1000, n / 8)

    if xf > 0 {
        for i in 0..<xf {
            let p = Float(i) / Float(xf)
            let a = p * (.pi / 2)

            out[i] =
                out[i] * Float(sin(Double(a)))
                + out[n - xf + i] * Float(cos(Double(a)))
        }
    }

    return out
}

// MARK: - WAV decoding

private struct ParsedNoiseWAV {
    let samples: [Float]
    let sampleRate: Int
}

private func parseWAVMono(url: URL) throws -> ParsedNoiseWAV {
    let data = try Data(contentsOf: url)
    let bytes = [UInt8](data)

    guard bytes.count >= 44 else {
        throw WAVError.invalid
    }

    guard ascii(bytes, 0, 4) == "RIFF",
          ascii(bytes, 8, 4) == "WAVE" else {
        throw WAVError.invalid
    }

    var pos = 12
    var format = 1
    var channels = 1
    var sampleRate = 44_100
    var bits = 16
    var dataOffset = -1
    var dataLength = 0

    while pos + 8 <= bytes.count {
        let id = ascii(bytes, pos, 4)
        let len = Int(readUInt32LE(bytes, pos + 4))
        let body = pos + 8

        guard body <= bytes.count else { break }

        if id == "fmt " && body + 16 <= bytes.count {
            format = Int(readUInt16LE(bytes, body))
            channels = max(
                1,
                Int(readUInt16LE(bytes, body + 2))
            )
            sampleRate = max(
                1,
                Int(readUInt32LE(bytes, body + 4))
            )
            bits = Int(readUInt16LE(bytes, body + 14))

            if format == 0xFFFE,
               len >= 26,
               body + 26 <= bytes.count {
                format = Int(readUInt16LE(bytes, body + 24))
            }
        } else if id == "data" {
            dataOffset = body
            dataLength = min(len, bytes.count - body)
            break
        }

        if len < 0 { break }
        pos = body + len + (len & 1)
    }

    guard dataOffset >= 0, dataLength > 0 else {
        throw WAVError.invalid
    }

    let bytesPerSample = bits / 8

    guard bytesPerSample > 0 else {
        throw WAVError.unsupported
    }

    let frames =
        dataLength / (bytesPerSample * channels)

    guard frames > 0 else {
        throw WAVError.invalid
    }

    var mono = [Float](repeating: 0, count: frames)

    for frame in 0..<frames {
        var sum: Float = 0

        for channel in 0..<channels {
            let offset =
                dataOffset
                + (frame * channels + channel) * bytesPerSample

            let value: Float

            switch true {
            case format == 3 && bits == 32:
                let raw = readUInt32LE(bytes, offset)
                value = Float(bitPattern: raw)

            case bits == 8:
                value =
                    Float(Int(bytes[offset]) - 128) / 128

            case bits == 16:
                let raw = Int16(bitPattern: readUInt16LE(bytes, offset))
                value = Float(raw) / 32768

            case bits == 24:
                var x =
                    Int(bytes[offset])
                    | (Int(bytes[offset + 1]) << 8)
                    | (Int(bytes[offset + 2]) << 16)

                if x & 0x800000 != 0 {
                    x |= -0x1000000
                }

                value = Float(x) / 8_388_608

            case bits == 32:
                let raw = Int32(bitPattern: readUInt32LE(bytes, offset))
                value = Float(raw) / 2_147_483_648

            default:
                value = 0
            }

            sum += value
        }

        mono[frame] =
            (sum / Float(channels))
                .clamped(to: -1...1)
    }

    return ParsedNoiseWAV(
        samples: mono,
        sampleRate: sampleRate
    )
}

private enum WAVError: Error {
    case invalid
    case unsupported
}

private func ascii(
    _ bytes: [UInt8],
    _ offset: Int,
    _ length: Int
) -> String {
    guard offset >= 0,
          length >= 0,
          offset + length <= bytes.count else {
        return ""
    }

    return String(
        bytes: bytes[offset..<(offset + length)],
        encoding: .ascii
    ) ?? ""
}

private func readUInt16LE(
    _ bytes: [UInt8],
    _ offset: Int
) -> UInt16 {
    UInt16(bytes[offset])
        | (UInt16(bytes[offset + 1]) << 8)
}

private func readUInt32LE(
    _ bytes: [UInt8],
    _ offset: Int
) -> UInt32 {
    UInt32(readUInt16LE(bytes, offset))
        | (UInt32(readUInt16LE(bytes, offset + 2)) << 16)
}

private func downsampleDisplay(
    _ samples: [Float],
    count: Int
) -> [Float] {
    guard !samples.isEmpty, count > 0 else {
        return []
    }

    if samples.count == 1 {
        return Array(repeating: samples[0], count: count)
    }

    return (0..<count).map { i in
        let index =
            min(
                samples.count - 1,
                max(
                    0,
                    i * (samples.count - 1) / max(1, count - 1)
                )
            )

        return samples[index]
    }
}

// MARK: - Small utilities

private extension Float {
    func clamped(to range: ClosedRange<Float>) -> Float {
        min(max(self, range.lowerBound), range.upperBound)
    }
}

private struct SeededRandom {
    private var state: UInt64

    init(seed: UInt64) {
        self.state = seed == 0 ? 0xA5A5A5A5A5A5A5A5 : seed
    }

    mutating func nextUInt64() -> UInt64 {
        state ^= state << 13
        state ^= state >> 7
        state ^= state << 17
        return state
    }

    mutating func nextFloat() -> Float {
        let value = nextUInt64() >> 40
        return Float(value) / Float(1 << 24)
    }
}

