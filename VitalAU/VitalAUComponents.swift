//
//  VitalAUComponents.swift
//  VitalAU
//
//  AUv3 GUI widgets matching Vital desktop FullInterface layout.
//

import SwiftUI
import UniformTypeIdentifiers
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Color Theme

enum VitalColors {
    // Matched to Vital default.vialskin / desktop FullInterface
    static let background   = Color(red: 32/255,  green: 35/255,  blue: 38/255)
    static let body         = Color(red: 52/255,  green: 55/255,  blue: 58/255)
    static let bodyHeading  = Color(red: 44/255,  green: 47/255,  blue: 50/255)
    static let widgetBg     = Color(red: 22/255,  green: 24/255,  blue: 27/255)
    static let headerBg     = Color(red: 26/255,  green: 28/255,  blue: 31/255)
    static let panelEdge    = Color.white.opacity(0.06)
    static let panelInset   = Color.black.opacity(0.28)
    static let accent       = Color(red: 170/255, green: 136/255, blue: 255/255) // osc purple
    static let accentDim    = Color(red: 110/255, green: 114/255, blue: 118/255)
    static let modTeal      = Color(red: 29/255,  green: 233/255, blue: 182/255) // env/lfo/macros
    static let warmOrange   = Color(red: 255/255, green: 176/255, blue: 64/255)  // filters
    static let bodyText     = Color(red: 220/255, green: 223/255, blue: 223/255)
    static let labelText    = Color(red: 120/255, green: 124/255, blue: 128/255)
    static let rotaryBody   = Color(red: 34/255,  green: 37/255,  blue: 40/255)
    static let rotaryBorder = Color(red: 68/255,  green: 71/255,  blue: 74/255)
    static let powerOn      = Color(red: 170/255, green: 136/255, blue: 255/255)
    static let powerOff     = Color(red: 72/255,  green: 74/255,  blue: 77/255)
    static let modRing      = Color(red: 80/255,  green: 230/255, blue: 110/255) // knob mod ring

    // Effect accents (Vital skin)
    static let fxChorus     = Color(red: 170/255, green: 136/255, blue: 255/255)
    static let fxCompressor = Color(red: 29/255,  green: 200/255, blue: 190/255)
    static let fxDelay      = Color(red: 255/255, green: 120/255, blue: 180/255)
    static let fxDistortion = Color(red: 255/255, green: 80/255,  blue: 80/255)
    static let fxEQ         = Color(red: 240/255, green: 230/255, blue: 200/255)
    static let fxFilter     = Color(red: 255/255, green: 160/255, blue: 60/255)
    static let fxFlanger    = Color(red: 255/255, green: 220/255, blue: 80/255)
    static let fxPhaser     = Color(red: 80/255,  green: 220/255, blue: 255/255)
    static let fxReverb     = Color(red: 140/255, green: 120/255, blue: 255/255)
}

// MARK: - Knob

struct VitalKnob: View {
    let label: String
    @Binding var value: Float
    var size: CGFloat = 44
    var color: Color = VitalColors.accent
    /// Vital parameter name. When set, the knob accepts mod-source drops and shows a mod ring.
    var modDestination: String? = nil
    /// Ready-made formatted value ("1.2 kHz", "250 ms"). Overrides the automatic text.
    var valueText: String? = nil
    /// Real range behind the 0…1 knob. The default 0…1 is shown and typed as 0–100 %.
    var minValue: Float = 0
    var maxValue: Float = 1
    /// Unit suffix for real-range values ("st", "Hz", "s").
    var unit: String = ""
    /// Small monospaced value readout under the label (always visible).
    var showsValue: Bool = false
    /// Puts the readout on the same row as the label, for panels with no spare height.
    var compactValue: Bool = false
    /// Converts a number typed in the entry popover into a 0…1 knob value (custom mappings).
    var textToValue: ((Double) -> Float)? = nil

    @Environment(\.auModEngine) private var engine
    @State private var dragStartValue: Float? = nil
    @State private var isDragging = false
    @State private var showEntry = false
    @GestureState private var touching = false

    private var angle: Double { Double(value) * 270.0 - 135.0 }

    private var isPercentRange: Bool { minValue == 0 && maxValue == 1 }

    /// Text shown in the bubble and in the subtitle.
    private var displayText: String {
        if let valueText { return valueText }
        if isPercentRange { return "\(Int((value * 100).rounded()))%" }
        let real = minValue + value * (maxValue - minValue)
        return Self.formatReal(real, low: minValue, high: maxValue, unit: unit)
    }

    private static func formatReal(_ v: Float, low: Float, high: Float, unit: String) -> String {
        let span = abs(high - low)
        let decimals = span >= 100 ? 0 : (span >= 10 ? 1 : 2)
        let factor = pow(10.0, Double(decimals))
        var rounded = (Double(v) * factor).rounded() / factor
        if rounded == 0 { rounded = 0 }   // no "-0.0"
        let body = String(format: low < 0 ? "%+.\(decimals)f" : "%.\(decimals)f", rounded)
        return unit.isEmpty ? body : body + " " + unit
    }

    private var entryHint: String {
        func g(_ x: Float) -> String { String(format: "%g", Double(x)) }
        if textToValue == nil && isPercentRange { return "0 – 100 %" }
        let range = "\(g(minValue)) … \(g(maxValue))"
        return unit.isEmpty ? range : range + " " + unit
    }

    private func applyTyped(_ typed: Double) {
        let normalized: Float
        if let textToValue {
            normalized = textToValue(typed)
        } else if isPercentRange {
            normalized = Float(typed / 100)
        } else if maxValue != minValue {
            normalized = (Float(typed) - minValue) / (maxValue - minValue)
        } else {
            return
        }
        guard normalized.isFinite else { return }
        dragStartValue = nil
        value = max(0, min(1, normalized))
    }

    private var subtitle: some View {
        Text(displayText)
            .font(.system(size: 8.5, weight: .medium, design: .monospaced))
            .foregroundColor(VitalColors.bodyText.opacity(0.85))
            .lineLimit(1)
            .minimumScaleFactor(0.7)
            .frame(height: 11)
    }

    @ViewBuilder
    private var caption: some View {
        if showsValue && compactValue && !label.isEmpty {
            HStack(spacing: 3) {
                VitalKnobLabel(label)
                subtitle
            }
        } else {
            if !label.isEmpty {
                VitalKnobLabel(label)
            }
            if showsValue {
                subtitle
            }
        }
    }

    var body: some View {
        VStack(spacing: 4) {
            ZStack {
                Circle()
                    .trim(from: 0.0, to: 0.75)
                    .stroke(VitalColors.rotaryBorder,
                            style: StrokeStyle(lineWidth: 3, lineCap: .round))
                    .rotationEffect(.degrees(135))
                Circle()
                    .trim(from: 0.0, to: CGFloat(value) * 0.75)
                    .stroke(color, style: StrokeStyle(lineWidth: 3, lineCap: .round))
                    .rotationEffect(.degrees(135))
                Circle()
                    .fill(VitalColors.rotaryBody)
                    .overlay(Circle().stroke(VitalColors.rotaryBorder, lineWidth: 1))
                    .padding(5)
                Circle()
                    .fill(Color.white)
                    .frame(width: 3, height: 3)
                    .offset(y: -(size / 2 - 9))
                    .rotationEffect(.degrees(angle))
            }
            .frame(width: size, height: size)
            .background(
                KnobBubbleAnchor(isActive: isDragging, name: label, value: displayText, color: color)
                    .allowsHitTesting(false)
            )
            .gesture(
                DragGesture(minimumDistance: 0)
                    .updating($touching) { _, state, _ in state = true }
                    .onChanged { g in
                        // Always start from the live value: it may have been typed or loaded.
                        if dragStartValue == nil { dragStartValue = value }
                        if !isDragging && (abs(g.translation.height) > 2 || abs(g.translation.width) > 2) {
                            isDragging = true
                        }
                        if g.translation.height != 0 {
                            let delta = Float(-g.translation.height / 200)
                            value = max(0, min(1, (dragStartValue ?? value) + delta))
                        }
                    }
                    .onEnded { _ in
                        dragStartValue = nil
                        isDragging = false
                    }
            )
            .onChange(of: touching) { isTouching in
                // GestureState resets on cancel too, so the bubble can never stay stuck.
                if !isTouching {
                    dragStartValue = nil
                    isDragging = false
                }
            }
            .simultaneousGesture(
                TapGesture(count: 2).onEnded {
                    guard engine?.armedModSource == nil else { return }
                    isDragging = false
                    showEntry = true
                }
            )
            .popover(isPresented: $showEntry) {
                KnobValueEntry(
                    title: label.isEmpty ? "VALOR" : label,
                    current: displayText,
                    hint: entryHint,
                    allowsNegative: minValue < 0,
                    accent: color,
                    onApply: { typed in
                        applyTyped(typed)
                        showEntry = false
                    },
                    onCancel: { showEntry = false }
                )
            }
            .modifier(KnobModRingModifier(destination: modDestination, value: value, size: size))
            caption
        }
        .modifier(KnobModDropModifier(destination: modDestination))
    }
}

// MARK: - Knob: exact value entry (double tap)

private struct KnobValueEntry: View {
    let title: String
    let current: String
    let hint: String
    let allowsNegative: Bool
    let accent: Color
    let onApply: (Double) -> Void
    let onCancel: () -> Void

    @State private var text = ""
    @FocusState private var focused: Bool

    private func apply() {
        let cleaned = text
            .replacingOccurrences(of: ",", with: ".")
            .replacingOccurrences(of: "%", with: "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard let typed = Double(cleaned), typed.isFinite else {
            onCancel()
            return
        }
        onApply(typed)
    }

    var body: some View {
        VStack(spacing: 8) {
            Text(title)
                .font(.system(size: 9, weight: .bold))
                .tracking(1)
                .foregroundColor(VitalColors.labelText)
            TextField(current, text: $text)
                .focused($focused)
                .multilineTextAlignment(.center)
                .textFieldStyle(.plain)
                .font(.system(size: 18, weight: .bold, design: .monospaced))
                .foregroundColor(accent)
                .padding(.vertical, 8)
                .background(VitalColors.widgetBg)
                .cornerRadius(6)
                #if os(iOS)
                .keyboardType(allowsNegative ? .numbersAndPunctuation : .decimalPad)
                #endif
                .onSubmit { apply() }
            Text(hint)
                .font(.system(size: 9, weight: .medium, design: .monospaced))
                .foregroundColor(VitalColors.labelText)
            HStack(spacing: 8) {
                Button(action: onCancel) {
                    Text("CANCELAR")
                        .font(.system(size: 9, weight: .bold))
                        .foregroundColor(VitalColors.labelText)
                        .frame(maxWidth: .infinity, minHeight: 30)
                        .background(VitalColors.bodyHeading)
                        .cornerRadius(5)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                Button(action: apply) {
                    Text("APLICAR")
                        .font(.system(size: 9, weight: .black))
                        .foregroundColor(.black)
                        .frame(maxWidth: .infinity, minHeight: 30)
                        .background(accent)
                        .cornerRadius(5)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .padding(12)
        .frame(width: 210)
        .background(VitalColors.background)
        .onAppear { DispatchQueue.main.async { focused = true } }
    }
}

// MARK: - Knob: floating value bubble

#if canImport(UIKit)

/// Dark capsule with a glowing border. Lives in the UIWindow, so no SwiftUI clip
/// (rounded panels, ScrollViews) can cut it off.
private final class KnobBubbleView: UIView {
    private let nameLabel = UILabel()
    private let valueLabel = UILabel()
    private let padH: CGFloat = 14
    private let padV: CGFloat = 6

    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        isHidden = true
        backgroundColor = UIColor(white: 0.06, alpha: 0.96)
        layer.borderWidth = 1.5
        layer.shadowOpacity = 0.6
        layer.shadowRadius = 8
        layer.shadowOffset = .zero
        nameLabel.font = UIFont.systemFont(ofSize: 8, weight: .bold)
        nameLabel.textColor = UIColor(white: 0.66, alpha: 1)
        nameLabel.textAlignment = .center
        valueLabel.font = UIFont.monospacedSystemFont(ofSize: 16, weight: .bold)
        valueLabel.textColor = .white
        valueLabel.textAlignment = .center
        addSubview(nameLabel)
        addSubview(valueLabel)
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    func configure(name: String, value: String, color: UIColor) {
        nameLabel.text = name
        nameLabel.isHidden = name.isEmpty
        valueLabel.text = value
        layer.borderColor = color.cgColor
        layer.shadowColor = color.cgColor
        let nameSize: CGSize = nameLabel.isHidden ? CGSize.zero : nameLabel.intrinsicContentSize
        let valueSize = valueLabel.intrinsicContentSize
        let width = max(max(nameSize.width, valueSize.width) + padH * 2, 60)
        let gap: CGFloat = nameLabel.isHidden ? 0 : 1
        let height = nameSize.height + gap + valueSize.height + padV * 2
        bounds = CGRect(x: 0, y: 0, width: width, height: height)
        nameLabel.frame = CGRect(x: 0, y: padV, width: width, height: nameSize.height)
        valueLabel.frame = CGRect(x: 0, y: padV + nameSize.height + gap, width: width, height: valueSize.height)
        layer.cornerRadius = height / 2
    }
}

/// One bubble shared by every knob.
private final class KnobBubbleLayer {
    static let shared = KnobBubbleLayer()

    private let bubble = KnobBubbleView(frame: .zero)
    private weak var owner: UIView?

    /// The bubble floats 60 pt above the knob so the finger never covers the reading.
    func show(owner: UIView, name: String, value: String, color: UIColor) {
        guard let window = owner.window else { return }
        self.owner = owner
        bubble.configure(name: name, value: value, color: color)
        if bubble.superview !== window { window.addSubview(bubble) }
        window.bringSubviewToFront(bubble)

        let anchor = owner.convert(owner.bounds, to: window)
        let size = bubble.bounds.size
        let lift: CGFloat = 60
        var centerY = anchor.minY - lift
        if centerY - size.height / 2 < window.safeAreaInsets.top + 4 {
            centerY = anchor.maxY + lift   // no room above: flip below
        }
        let minX = size.width / 2 + 4
        let maxX = window.bounds.width - size.width / 2 - 4
        let centerX = maxX >= minX ? min(max(anchor.midX, minX), maxX) : window.bounds.midX
        bubble.center = CGPoint(x: centerX, y: centerY)
        bubble.isHidden = false
    }

    func hide(owner: UIView) {
        guard self.owner === owner else { return }
        self.owner = nil
        bubble.isHidden = true
    }
}

private final class KnobBubbleAnchorView: UIView {
    override func willMove(toWindow newWindow: UIWindow?) {
        super.willMove(toWindow: newWindow)
        if newWindow == nil { KnobBubbleLayer.shared.hide(owner: self) }
    }
}

private struct KnobBubbleAnchor: UIViewRepresentable {
    let isActive: Bool
    let name: String
    let value: String
    let color: Color

    func makeUIView(context: Context) -> KnobBubbleAnchorView {
        let view = KnobBubbleAnchorView()
        view.isUserInteractionEnabled = false
        view.backgroundColor = .clear
        return view
    }

    func updateUIView(_ uiView: KnobBubbleAnchorView, context: Context) {
        if isActive {
            KnobBubbleLayer.shared.show(owner: uiView, name: name, value: value, color: UIColor(color))
        } else {
            KnobBubbleLayer.shared.hide(owner: uiView)
        }
    }
}

#else

private struct KnobBubbleAnchor: View {
    let isActive: Bool
    let name: String
    let value: String
    let color: Color

    var body: some View { Color.clear }
}

#endif

// MARK: - Modulation: drag & drop + knob rings

private struct AUModEngineKey: EnvironmentKey {
    static let defaultValue: VitalAUViewModel? = nil
}

extension EnvironmentValues {
    /// Engine used by knobs for drag & drop and mod rings (set once in ContentView).
    var auModEngine: VitalAUViewModel? {
        get { self[AUModEngineKey.self] }
        set { self[AUModEngineKey.self] = newValue }
    }
}

/// Drag payload for ENV / LFO / RND / MACRO labels.
enum AUModSourceDrag {
    static let prefix = "vitalmod:"

    static func provider(_ source: String) -> NSItemProvider {
        NSItemProvider(object: (prefix + source) as NSString)
    }

    static func source(from text: String) -> String? {
        text.hasPrefix(prefix) ? String(text.dropFirst(prefix.count)) : nil
    }

    /// Compact badge name: env_1 → E1, lfo_2 → L2, random_3 → R3, macro_control_4 → M4.
    static func shortName(_ source: String) -> String {
        let number = source.split(separator: "_").last.map(String.init) ?? ""
        if source.hasPrefix("env_") { return "E" + number }
        if source.hasPrefix("lfo_") { return "L" + number }
        if source.hasPrefix("random_") { return "R" + number }
        if source.hasPrefix("macro_control_") { return "M" + number }
        if source == "mod_wheel" { return "MW" }
        return String(source.prefix(3)).uppercased()
    }

    static func longName(_ source: String) -> String {
        source.replacingOccurrences(of: "macro_control", with: "macro")
            .replacingOccurrences(of: "random", with: "rnd")
            .replacingOccurrences(of: "_", with: " ")
            .uppercased()
    }
}

extension View {
    /// Makes a source label draggable onto any knob (touch and hold, then drag).
    func modSourceDrag(_ source: String) -> some View {
        onDrag { AUModSourceDrag.provider(source) }
    }
}

private struct ModSourceDropDelegate: DropDelegate {
    @Binding var isTargeted: Bool
    let onSource: @MainActor (String) -> Void

    func validateDrop(info: DropInfo) -> Bool {
        info.hasItemsConforming(to: [UTType.utf8PlainText])
    }

    func dropEntered(info: DropInfo) { isTargeted = true }

    func dropExited(info: DropInfo) { isTargeted = false }

    func dropUpdated(info: DropInfo) -> DropProposal? { DropProposal(operation: .copy) }

    func performDrop(info: DropInfo) -> Bool {
        isTargeted = false
        guard let provider = info.itemProviders(for: [UTType.utf8PlainText]).first else { return false }
        let deliver = onSource
        _ = provider.loadObject(ofClass: NSString.self) { object, _ in
            guard let text = object as? NSString,
                  let source = AUModSourceDrag.source(from: text as String) else { return }
            Task { @MainActor in deliver(source) }
        }
        return true
    }
}

// MARK: - Modulation: Tap-to-Assign (finger, no mouse)

/// Double tap or long press on a source label arms it.
private struct AUModTapArmModifier: ViewModifier {
    let source: String
    @Environment(\.auModEngine) private var engine

    func body(content: Content) -> some View {
        content
            .simultaneousGesture(TapGesture(count: 2).onEnded { engine?.armModSource(source) })
            .simultaneousGesture(LongPressGesture(minimumDuration: 0.4).onEnded { _ in
                engine?.armModSource(source)
            })
    }
}

extension View {
    func modTapArm(_ source: String) -> some View {
        modifier(AUModTapArmModifier(source: source))
    }
}

/// Small LINK button: the most reliable way to arm a source by touch.
struct AUModLinkButton: View {
    let source: String
    var compact: Bool = false
    @Environment(\.auModEngine) private var engine

    var body: some View {
        Button { engine?.armModSource(source) } label: {
            Group {
                if compact {
                    Image(systemName: "link")
                        .font(.system(size: 8, weight: .black))
                        .frame(width: 18, height: 18)
                } else {
                    Text("LINK")
                        .font(.system(size: 8, weight: .black))
                        .padding(.horizontal, 8)
                        .frame(height: 24)
                }
            }
            .foregroundColor(.black)
            .background(VitalColors.modRing)
            .cornerRadius(3)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// Green banner shown while a source is armed.
struct AUModAssignBanner: View {
    let source: String
    let onCancel: () -> Void

    var body: some View {
        HStack(spacing: 10) {
            Text("Toca una perilla para conectar \(AUModSourceDrag.longName(source))")
                .font(.system(size: 12, weight: .bold))
                .foregroundColor(.black)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
            Button(action: onCancel) {
                Text("Cancelar")
                    .font(.system(size: 12, weight: .black))
                    .foregroundColor(VitalColors.modRing)
                    .padding(.horizontal, 10).padding(.vertical, 6)
                    .background(Color.black)
                    .cornerRadius(4)
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 12).padding(.vertical, 6)
        .background(VitalColors.modRing)
        .cornerRadius(6)
        .shadow(color: .black.opacity(0.4), radius: 4, y: 2)
        .padding(.horizontal, 8)
    }
}

/// Covers a knob while a source is armed: one tap connects it, without moving the knob.
private struct AUModAssignOverlay: View {
    @ObservedObject var engine: VitalAUViewModel
    let destination: String

    var body: some View {
        if engine.armedModSource != nil {
            RoundedRectangle(cornerRadius: 6)
                .fill(VitalColors.modRing.opacity(0.18))
                .overlay(RoundedRectangle(cornerRadius: 6).stroke(VitalColors.modRing, lineWidth: 1.5))
                .padding(-3)
                .contentShape(Rectangle())
                .onTapGesture { engine.assignArmedModulation(to: destination) }
        }
    }
}

private struct KnobModDropModifier: ViewModifier {
    let destination: String?
    @Environment(\.auModEngine) private var engine
    @State private var isTargeted = false

    func body(content: Content) -> some View {
        if let destination, let engine {
            content
                .overlay(
                    RoundedRectangle(cornerRadius: 6)
                        .stroke(isTargeted ? VitalColors.modRing : Color.clear, lineWidth: 2)
                        .padding(-3)
                        .allowsHitTesting(false)
                )
                .overlay(AUModAssignOverlay(engine: engine, destination: destination))
                .onDrop(of: [UTType.utf8PlainText], delegate: ModSourceDropDelegate(
                    isTargeted: $isTargeted,
                    onSource: { source in
                        engine.assignModulation(source: source, destination: destination)
                    }
                ))
        } else {
            content
        }
    }
}

private struct KnobModRingModifier: ViewModifier {
    let destination: String?
    let value: Float
    let size: CGFloat
    @Environment(\.auModEngine) private var engine

    func body(content: Content) -> some View {
        if let destination, let engine {
            content.overlay(
                ModRingLayer(engine: engine, destination: destination, value: value, size: size)
            )
        } else {
            content
        }
    }
}

/// Annulus used as the ring's touch area, so the knob centre still moves the knob itself.
private struct ModRingHitShape: Shape {
    let innerRadius: CGFloat

    func path(in rect: CGRect) -> Path {
        var p = Path()
        p.addEllipse(in: rect)
        p.addEllipse(in: CGRect(x: rect.midX - innerRadius, y: rect.midY - innerRadius,
                                width: innerRadius * 2, height: innerRadius * 2))
        return p
    }
}

/// Green modulation range around a knob. Slide up/down or tap on it to set the amount.
private struct ModRingLayer: View {
    @ObservedObject var engine: VitalAUViewModel
    let destination: String
    let value: Float
    let size: CGFloat

    @State private var selectedSource: String? = nil
    @State private var startAmount: Float = 0
    @State private var isSliding = false

    var body: some View {
        let connections = engine.modulations(to: destination)
        if let active = activeConnection(in: connections) {
            ZStack {
                ring(active)
                badge(active, connections: connections)
                    .offset(x: size / 2 + 2, y: -(size / 2))
            }
        }
    }

    private func activeConnection(in list: [ModConnection]) -> ModConnection? {
        list.first { $0.source == selectedSource }
            ?? list.first { $0.amount != 0 }
            ?? list.first
    }

    private func ring(_ c: ModConnection) -> some View {
        let end = c.bipolar ? value + c.amount / 2 : value + c.amount
        let start = c.bipolar ? value - c.amount / 2 : value
        let low = CGFloat(max(0, min(1, min(start, end))))
        let high = CGFloat(max(0, min(1, max(start, end))))
        let diameter = size + 8
        let side = size + 16
        let dotAngle = Double(max(0, min(1, end))) * 270.0 - 135.0

        return ZStack {
            Circle()
                .trim(from: 0, to: 0.75)
                .stroke(VitalColors.modRing.opacity(0.22), style: StrokeStyle(lineWidth: 2.5, lineCap: .round))
                .rotationEffect(.degrees(135))
                .frame(width: diameter, height: diameter)
            Circle()
                .trim(from: low * 0.75, to: high * 0.75)
                .stroke(VitalColors.modRing, style: StrokeStyle(lineWidth: 2.5, lineCap: .round))
                .rotationEffect(.degrees(135))
                .frame(width: diameter, height: diameter)
            Circle()
                .fill(VitalColors.modRing)
                .frame(width: 4.5, height: 4.5)
                .offset(y: -diameter / 2)
                .rotationEffect(.degrees(dotAngle))
        }
        .opacity(c.bypass ? 0.35 : 1)
        .frame(width: side, height: side)
        .contentShape(ModRingHitShape(innerRadius: max(8, size / 2 - 3)), eoFill: true)
        .gesture(
            DragGesture(minimumDistance: 0)
                .onChanged { g in
                    if g.translation == .zero {
                        startAmount = c.amount
                        selectedSource = c.source
                        isSliding = false
                    }
                    if abs(g.translation.height) > 3 { isSliding = true }
                    if isSliding {
                        setAmount(startAmount + Float(-g.translation.height / 200), source: c.source)
                    }
                }
                .onEnded { g in
                    // A tap (no slide) moves the end of the range to the tapped position.
                    if !isSliding && abs(g.translation.width) < 6 && abs(g.translation.height) < 6 {
                        let dx = Double(g.location.x - side / 2)
                        let dy = Double(g.location.y - side / 2)
                        let degrees = atan2(dx, -dy) * 180 / Double.pi
                        let position = Float(max(0, min(1, (degrees + 135) / 270)))
                        let offset = position - value
                        let amount = c.bipolar ? abs(offset) * 2 * (c.amount < 0 ? -1 : 1) : offset
                        setAmount(amount, source: c.source)
                    }
                    isSliding = false
                }
        )
    }

    private func setAmount(_ amount: Float, source: String) {
        engine.setRingModulation(source: source, destination: destination, amount: amount)
    }

    /// Source name (amount while sliding). Opens a menu to pick a source, flip polarity or remove.
    private func badge(_ active: ModConnection, connections: [ModConnection]) -> some View {
        let extra = connections.count > 1 ? "+\(connections.count - 1)" : ""
        let text = isSliding ? active.amountPercentText : AUModSourceDrag.shortName(active.source) + extra
        return Menu {
            ForEach(connections) { c in
                Button { selectedSource = c.source } label: {
                    Label("\(AUModSourceDrag.longName(c.source))  \(c.amountPercentText)",
                          systemImage: c.source == active.source ? "checkmark" : "waveform")
                }
            }
            Divider()
            Button(active.bipolar ? "Set Unipolar" : "Set Bipolar") {
                engine.setModulationBipolar(source: active.source, destination: destination, !active.bipolar)
            }
            Button(role: .destructive) {
                engine.removeRingModulation(source: active.source, destination: destination)
                selectedSource = nil
            } label: {
                Label("Remove \(AUModSourceDrag.longName(active.source))", systemImage: "trash")
            }
        } label: {
            Text(text)
                .font(.system(size: 6.5, weight: .black, design: .monospaced))
                .foregroundColor(.black)
                .fixedSize()
                .padding(.horizontal, 2.5).padding(.vertical, 1.5)
                .background(VitalColors.modRing)
                .cornerRadius(2)
        }
    }
}

/// Desktop-style knob caption: light text on a dark recessed tag.
struct VitalKnobLabel: View {
    let text: String
    init(_ text: String) { self.text = text }

    var body: some View {
        Text(text)
            .font(.system(size: 7, weight: .semibold))
            .tracking(0.5)
            .foregroundColor(Color(white: 0.92))
            .lineLimit(1)
            .minimumScaleFactor(0.75)
            .padding(.horizontal, 5)
            .padding(.vertical, 2)
            .background(
                RoundedRectangle(cornerRadius: 2)
                    .fill(Color(white: 0.11))
                    .overlay(
                        RoundedRectangle(cornerRadius: 2)
                            .stroke(Color.white.opacity(0.08), lineWidth: 1)
                    )
            )
    }
}

/// Vertical module title strip (OSC 1 / SMP) matching desktop Vital.
struct VitalVerticalTitle: View {
    let title: String
    @Binding var isOn: Bool
    var color: Color = VitalColors.accent
    /// Compact mode for short rows (SAMPLE) so the power LED isn't clipped.
    var compact: Bool = false

    var body: some View {
        VStack(spacing: compact ? 4 : 0) {
            Circle()
                .fill(isOn ? color : VitalColors.powerOff)
                .frame(width: compact ? 9 : 8, height: compact ? 9 : 8)
                .shadow(color: isOn ? color.opacity(0.85) : .clear, radius: 4)
                .frame(width: 20, height: compact ? 20 : 24)
                .contentShape(Rectangle())
                .onTapGesture { isOn.toggle() }
                .padding(.top, compact ? 4 : 6)

            if !compact { Spacer(minLength: 2) }

            Text(title)
                .font(.system(size: compact ? 9 : 10, weight: .bold))
                .tracking(1.2)
                .foregroundColor(isOn ? VitalColors.bodyText : VitalColors.labelText)
                .fixedSize()
                .rotationEffect(.degrees(-90))
                .frame(width: 18, height: compact ? 36 : 72)

            if !compact { Spacer(minLength: 2) }
        }
        .frame(width: 24)
        .frame(maxHeight: .infinity)
        .background(VitalColors.bodyHeading)
        .overlay(Rectangle().frame(width: 1)
            .foregroundColor(VitalColors.panelEdge), alignment: .trailing)
    }
}

/// Sample / audio buffer waveform viewer (desktop SMP style).
struct SampleWaveformView: View {
    var samples: [Float]
    var color: Color = VitalColors.accent
    var active: Bool = true

    var body: some View {
        Canvas { ctx, size in
            let w = size.width, h = size.height
            let mid = h * 0.5
            let amp = mid * 0.78

            // Center line
            var midLine = Path()
            midLine.move(to: .init(x: 0, y: mid))
            midLine.addLine(to: .init(x: w, y: mid))
            ctx.stroke(midLine, with: .color(Color.white.opacity(0.06)), lineWidth: 1)

            guard !samples.isEmpty else {
                // Empty placeholder: quiet noise hint
                var path = Path()
                let steps = Int(w)
                for i in 0...steps {
                    let t = Double(i) / Double(max(steps, 1))
                    let n = sin(t * 40) * 0.08 + sin(t * 97) * 0.04
                    let y = mid - n * amp
                    if i == 0 { path.move(to: .init(x: t * w, y: y)) }
                    else { path.addLine(to: .init(x: t * w, y: y)) }
                }
                ctx.stroke(path, with: .color(color.opacity(0.25)),
                           style: StrokeStyle(lineWidth: 1, lineCap: .round))
                return
            }

            var path = Path()
            let n = samples.count
            for i in 0..<Int(w) {
                let idx = min(n - 1, i * n / max(Int(w), 1))
                let y = mid - Double(samples[idx]) * amp
                if i == 0 { path.move(to: .init(x: Double(i), y: y)) }
                else { path.addLine(to: .init(x: Double(i), y: y)) }
            }
            var fill = path
            fill.addLine(to: .init(x: w, y: mid))
            fill.addLine(to: .init(x: 0, y: mid))
            fill.closeSubpath()
            ctx.fill(fill, with: .color(color.opacity(active ? 0.22 : 0.08)))
            ctx.stroke(path, with: .color(color.opacity(active ? 0.25 : 0.1)),
                       style: StrokeStyle(lineWidth: 4, lineCap: .round))
            ctx.stroke(path, with: .color(color.opacity(active ? 0.95 : 0.4)),
                       style: StrokeStyle(lineWidth: 1.4, lineCap: .round))
        }
        .background(
            RoundedRectangle(cornerRadius: 3)
                .fill(VitalColors.widgetBg)
                .overlay(RoundedRectangle(cornerRadius: 3).stroke(Color.black.opacity(0.45), lineWidth: 1))
        )
        .opacity(active ? 1 : 0.45)
    }
}

// MARK: - Waveform display

struct WavetableView: View {
    var waveShape: Int = 0
    var color: Color = VitalColors.accent

    var body: some View {
        Canvas { ctx, size in
            let w = size.width, h = size.height
            let mid = h * 0.5, amp = mid * 0.72
            let cycles = 3.0
            var path = Path()
            var started = false
            let steps = Int(w * 2)
            for i in 0...steps {
                let t = Double(i) / Double(steps)
                let phase = (t * cycles).truncatingRemainder(dividingBy: 1.0)
                let x = t * w
                let y: Double
                switch waveShape {
                case 0:  y = mid + (phase * 2 - 1) * amp
                case 1:  y = mid - sin(phase * .pi * 2) * amp
                case 2:  y = mid - (phase < 0.5 ? (phase * 4 - 1) : (3 - phase * 4)) * amp
                default: y = mid - (phase < 0.5 ? 1.0 : -1.0) * amp
                }
                if !started { path.move(to: .init(x: x, y: y)); started = true }
                else        { path.addLine(to: .init(x: x, y: y)) }
            }
            var fill = path
            fill.addLine(to: .init(x: w, y: h))
            fill.addLine(to: .init(x: 0, y: h))
            fill.closeSubpath()
            ctx.fill(fill, with: .color(color.opacity(0.18)))
            ctx.stroke(path, with: .color(color.opacity(0.2)),
                       style: StrokeStyle(lineWidth: 5, lineCap: .round))
            ctx.stroke(path, with: .color(color.opacity(0.9)),
                       style: StrokeStyle(lineWidth: 1.5, lineCap: .round))
        }
        .background(
            RoundedRectangle(cornerRadius: 3)
                .fill(VitalColors.widgetBg)
                .overlay(RoundedRectangle(cornerRadius: 3).stroke(Color.black.opacity(0.45), lineWidth: 1))
        )
    }
}

// MARK: - Wavetable 3D

struct Wavetable3DView: View {
    var frames: [[Float]]
    var color: Color = VitalColors.accent

    private var slices: [[Float]] {
        guard !frames.isEmpty else { return [] }
        let n = min(8, frames.count)
        if frames.count <= n { return frames }
        return (0..<n).map { i in
            let idx = i * (frames.count - 1) / max(n - 1, 1)
            return frames[min(idx, frames.count - 1)]
        }
    }

    var body: some View {
        Canvas { ctx, size in
            let s = slices
            let n = s.count
            guard n > 0 else { return }
            let w = size.width, h = size.height
            let depthY  = n > 1 ? h * 0.28 / Double(n - 1) : 0.0
            let depthX  = n > 1 ? w * 0.12 / Double(n - 1) : 0.0
            let drawW   = w - depthX * Double(n - 1)
            let amp     = (h - depthY * Double(n - 1)) * 0.40
            let frontMY = h * 0.70
            for fi in 0..<n {
                let slice = s[fi]
                let t     = Double(fi) / Double(max(n - 1, 1))
                let depth = Double(n - 1 - fi)
                let origX = depth * depthX
                let midY  = frontMY - depth * depthY
                let opacity = 0.25 + 0.75 * t
                var path = Path()
                let ns = slice.count
                guard ns > 1 else { continue }
                for si in 0...Int(drawW) {
                    let pct  = Double(si) / drawW
                    let sIdx = min(Int(pct * Double(ns - 1)), ns - 1)
                    let py   = midY - Double(slice[sIdx]) * amp
                    let px   = origX + Double(si)
                    if si == 0 { path.move(to: .init(x: px, y: py)) }
                    else       { path.addLine(to: .init(x: px, y: py)) }
                }
                ctx.stroke(path, with: .color(color.opacity(opacity * 0.22)),
                           style: StrokeStyle(lineWidth: 4, lineCap: .round))
                ctx.stroke(path, with: .color(color.opacity(opacity)),
                           style: StrokeStyle(lineWidth: fi == n - 1 ? 1.5 : 1.0,
                                              lineCap: .round))
            }
        }
        .background(
            RoundedRectangle(cornerRadius: 3)
                .fill(VitalColors.widgetBg)
                .overlay(RoundedRectangle(cornerRadius: 3).stroke(Color.black.opacity(0.45), lineWidth: 1))
        )
    }
}

// MARK: - Filter curve

struct FilterCurveView: View {
    var cutoff: Float = 0.5
    var resonance: Float = 0.5
    var color: Color = VitalColors.accent

    var body: some View {
        Canvas { ctx, size in
            let w = size.width, h = size.height
            for t in [0.25, 0.5, 0.75] {
                var g = Path()
                g.move(to: .init(x: t * w, y: 0))
                g.addLine(to: .init(x: t * w, y: h))
                ctx.stroke(g, with: .color(.white.opacity(0.05)), lineWidth: 1)
                var gh = Path()
                gh.move(to: .init(x: 0, y: t * h))
                gh.addLine(to: .init(x: w, y: t * h))
                ctx.stroke(gh, with: .color(.white.opacity(0.05)), lineWidth: 1)
            }
            var path = Path()
            let cutX = Double(cutoff)
            let res  = Double(resonance)
            for i in 0...Int(w) {
                let t    = Double(i) / w
                let dist = t - cutX
                let peak = res * 2.2 * exp(-dist * dist / 0.0025)
                let roll = dist > 0 ? -dist * 4.8 : 0.0
                let gain = max(0.0, min(1.0, 0.5 + (roll + peak) / 3.5))
                let y    = h * (1.0 - gain * 0.85 + 0.05)
                if i == 0 { path.move(to: .init(x: t * w, y: y)) }
                else       { path.addLine(to: .init(x: t * w, y: y)) }
            }
            var fill = path
            fill.addLine(to: .init(x: w, y: h))
            fill.addLine(to: .init(x: 0,  y: h))
            fill.closeSubpath()
            ctx.fill(fill, with: .color(color.opacity(0.45)))
            ctx.stroke(path, with: .color(color.opacity(0.22)),
                       style: StrokeStyle(lineWidth: 5, lineCap: .round))
            ctx.stroke(path, with: .color(color.opacity(0.9)),
                       style: StrokeStyle(lineWidth: 1.5, lineCap: .round))
            let cx = cutX * w
            var mk = Path()
            mk.move(to: .init(x: cx, y: 0))
            mk.addLine(to: .init(x: cx, y: h))
            ctx.stroke(mk, with: .color(color.opacity(0.35)),
                       style: StrokeStyle(lineWidth: 1, dash: [4, 3]))
        }
        .background(
            RoundedRectangle(cornerRadius: 3)
                .fill(VitalColors.widgetBg)
                .overlay(RoundedRectangle(cornerRadius: 3).stroke(Color.black.opacity(0.45), lineWidth: 1))
        )
    }
}

// MARK: - Envelope shape (DAHDSR-aware)

struct EnvelopeShapeView: View {
    var delay: Float = 0
    var attack: Float
    var hold: Float = 0
    var decay: Float
    var sustain: Float
    var release: Float
    /// env_N_decay_power (-6…+6). 0 = straight line, negative = concave "L" fall, positive = convex.
    var decayPower: Float = 0
    var color: Color = VitalColors.accent

    /// Vital's power scale: 0…1 in, 0…1 out, bent by `power`.
    private static func powerScale(_ t: Double, _ power: Double) -> Double {
        if abs(power) < 0.01 { return t }
        return (exp(power * t) - 1) / (exp(power) - 1)
    }

    var body: some View {
        Canvas { ctx, size in
            let w = size.width, h = size.height
            let pad = h * 0.1
            let sustainHold = 0.18
            let total = Double(delay + attack + hold + decay + release) + sustainHold + 0.001
            let xDel = Double(delay) / total * w
            let xA = xDel + Double(attack) / total * w
            let xH = xA + Double(hold) / total * w
            let xD = xH + Double(decay) / total * w
            let xS = xD + sustainHold / total * w
            let xR = min(w, xS + Double(release) / total * w)
            let yT = pad, yB = h - pad
            let yS = yT + (yB - yT) * (1.0 - Double(sustain))

            var path = Path()
            path.move(to: .init(x: 0, y: yB))
            path.addLine(to: .init(x: xDel, y: yB))
            path.addLine(to: .init(x: xA, y: yT))
            path.addLine(to: .init(x: xH, y: yT))
            let steps = 28
            for k in 1...steps {
                let t = Double(k) / Double(steps)
                let p = Self.powerScale(t, Double(decayPower))
                path.addLine(to: .init(x: xH + (xD - xH) * t, y: yT + (yS - yT) * p))
            }
            path.addLine(to: .init(x: xS, y: yS))
            path.addLine(to: .init(x: xR, y: yB))

            var fill = path
            fill.addLine(to: .init(x: 0, y: yB))
            fill.closeSubpath()
            ctx.fill(fill, with: .color(color.opacity(0.12)))
            ctx.stroke(path, with: .color(color.opacity(0.25)),
                       style: StrokeStyle(lineWidth: 5, lineCap: .round, lineJoin: .round))
            ctx.stroke(path, with: .color(color.opacity(0.95)),
                       style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
        }
        .background(
            RoundedRectangle(cornerRadius: 3)
                .fill(VitalColors.widgetBg)
                .overlay(RoundedRectangle(cornerRadius: 3).stroke(Color.black.opacity(0.45), lineWidth: 1))
        )
    }
}

// MARK: - Shared constants

private let waveNames = ["SAW", "SIN", "TRI", "SQ"]
private let destNames = ["F1", "F2", "F1+2", "FX", "OUT"]
private let filterModelNames = ["ANL", "DIR", "LAD", "DIG", "DIO", "FMT", "CMB", "PHS"]
private let spectralMorphNames = [
    "NONE", "VOC", "FORM", "HARM", "INH", "SMEAR", "RAND", "LP", "HP", "DISP", "SHEP", "SKEW"
]
private let distortionTypeNames = [
    "NONE", "SYNC", "FORM", "QUANT", "BEND", "SQZ", "PULSE",
    "FM <- A", "FM <- B", "FM <- SMP", "RM <- A", "RM <- B", "RM <- SMP"
]
private let randomStyleNames = ["PERLIN", "S&H", "SMOOTH", "WALK"]

private func powerLED(on: Binding<Bool>, color: Color) -> some View {
    Circle()
        .fill(on.wrappedValue ? color : VitalColors.powerOff)
        .frame(width: 8, height: 8)
        .shadow(color: on.wrappedValue ? color.opacity(0.85) : .clear, radius: 4)
        .frame(width: 16, height: 28)
        .contentShape(Rectangle())
        .onTapGesture { on.wrappedValue.toggle() }
}

private func sectionChrome<Content: View>(@ViewBuilder content: () -> Content) -> some View {
    content()
        .background(
            RoundedRectangle(cornerRadius: 5)
                .fill(VitalColors.body)
                .overlay(
                    RoundedRectangle(cornerRadius: 5)
                        .stroke(VitalColors.panelEdge, lineWidth: 1)
                )
                .shadow(color: VitalColors.panelInset, radius: 0, x: 0, y: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 5))
}

/// Exact percentage label ("0 %" … "100 %") for knobs shown as a percent.
private func percentLabel(_ v: Float) -> String { "\(Int((v * 100).rounded())) %" }

/// Compact ◀ value ▶ stepper for tempo-synced rates (names come from the caller).
private func tempoStepper(label: String, names: [String], value: Int, color: Color,
                          onChange: @escaping (Int) -> Void) -> some View {
    let maxIdx = max(0, names.count - 1)
    let idx = min(max(value, 0), maxIdx)
    return HStack(spacing: 0) {
        VitalKnobLabel(label)
        Button { onChange(max(0, idx - 1)) } label: {
            Image(systemName: "chevron.left").font(.system(size: 8))
                .foregroundColor(VitalColors.labelText).frame(width: 20, height: 22)
        }.buttonStyle(.plain)
        Text(names.isEmpty ? "" : names[idx])
            .font(.system(size: 9, weight: .bold, design: .monospaced))
            .foregroundColor(color)
            .frame(minWidth: 34)
        Button { onChange(min(maxIdx, idx + 1)) } label: {
            Image(systemName: "chevron.right").font(.system(size: 8))
                .foregroundColor(VitalColors.labelText).frame(width: 20, height: 22)
        }.buttonStyle(.plain)
    }
    .background(VitalColors.widgetBg).cornerRadius(3)
}

// MARK: - Oscillator section (Vital columns)

struct OscillatorSection: View {
    let title: String
    @Binding var isOn: Bool
    @Binding var waveform: Int
    @Binding var waveFrame: Float
    @Binding var level: Float
    @Binding var pan: Float
    @Binding var transpose: Float   // real semitones, −48..+48
    @Binding var destination: Int   // 0..4
    @Binding var unisonVoices: Int
    @Binding var unisonDetune: Float
    @Binding var phase: Float
    @Binding var spectralMorphType: Int
    @Binding var spectralMorphAmount: Float
    @Binding var distortionType: Int
    @Binding var distortionAmount: Float
    var displayFrames: [[Float]] = []
    var wavetableName: String = "Init"
    var knobSize: CGFloat = 28
    var onWavetableLoaded: ((URL) -> Void)? = nil
    /// Engine-driven TUNE knob position (0-1). When nil the knob keeps a local value.
    var tuneValue: Float? = nil
    var onTuneChanged: ((Float) -> Void)? = nil
    var onEditWavetable: (() -> Void)? = nil
    /// Unison BLEND (osc_N_unison_blend). The knob is hidden when nil.
    var unisonBlend: Binding<Float>? = nil
    /// DIRECT OUT switch. Hidden when nil.
    var directOut: Binding<Bool>? = nil

    @State private var tune: Float = 0.5
    @State private var transDragStart: Int? = nil
    @State private var showWavetablePicker = false
    @State private var isDropTargeted = false
    @State private var dropStatus: String? = nil

    private var semitones: Int { Int(transpose.rounded()) }

    /// "0 st", "-5 st", "+7 st"
    private var semitoneText: String { semitones > 0 ? "+\(semitones) st" : "\(semitones) st" }

    /// "(-2 oct)" on exact non-zero octaves, otherwise empty.
    private var octaveText: String {
        guard semitones != 0, semitones % 12 == 0 else { return "" }
        let octaves = semitones / 12
        return octaves > 0 ? "(+\(octaves) oct)" : "(\(octaves) oct)"
    }

    private func setSemitones(_ v: Int) {
        let clamped = min(max(v, -48), 48)
        if clamped != semitones { transpose = Float(clamped) }
    }

    /// 1-based number of this oscillator, parsed from its title ("OSC 2" → 2).
    private var oscNumber: Int { Int(title.filter(\.isNumber)) ?? 1 }

    /// Distortion names with the real FM/RM modulator, mirroring
    /// ProducersModule::getFirst/SecondModulationIndex:
    /// OSC1 → A=OSC2, B=OSC3 · OSC2 → A=OSC1, B=OSC3 · OSC3 → A=OSC1, B=OSC2.
    private var distortionNames: [String] {
        let n = oscNumber - 1
        let firstIdx = (n == 0) ? 1 : 0
        let secondIdx = (n == 1) ? 2 : firstIdx + 1
        let a = "OSC \(firstIdx + 1)"
        let b = "OSC \(secondIdx + 1)"
        return [
            "NONE", "SYNC", "FORM", "QUANT", "BEND", "SQZ", "PULSE",
            "FM <- \(a)", "FM <- \(b)", "FM <- SMP",
            "RM <- \(a)", "RM <- \(b)", "RM <- SMP"
        ]
    }

    var body: some View {
        HStack(spacing: 0) {
            VitalVerticalTitle(title: title, isOn: $isOn, color: VitalColors.accent)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 0) {
                    // Level/Pan + Pitch packed tightly like desktop
                    HStack(spacing: 0) {
                        colPower
                        colPitch
                    }
                    Divider().background(Color.white.opacity(0.08))
                    colWave
                    Divider().background(Color.white.opacity(0.08))
                    colUnison
                    Divider().background(Color.white.opacity(0.08))
                    colPhase
                    Divider().background(Color.white.opacity(0.08))
                    colSpectral
                    Divider().background(Color.white.opacity(0.08))
                    colDistortion
                }
            }
        }
        .frame(height: 148)
        .background(
            RoundedRectangle(cornerRadius: 5)
                .fill(VitalColors.body)
                .overlay(
                    RoundedRectangle(cornerRadius: 5)
                        .stroke(isDropTargeted ? VitalColors.accent : VitalColors.panelEdge,
                                lineWidth: isDropTargeted ? 2 : 1)
                )
        )
        .clipShape(RoundedRectangle(cornerRadius: 5))
        .overlay(alignment: .bottom) {
            if let dropStatus {
                Text(dropStatus)
                    .font(.system(size: 9, weight: .bold))
                    .foregroundColor(.black)
                    .padding(.horizontal, 8).padding(.vertical, 3)
                    .background(VitalColors.accent)
                    .cornerRadius(3)
                    .padding(.bottom, 4)
                    .transition(.opacity)
            }
        }
        .contentShape(Rectangle())
        .animation(.easeInOut(duration: 0.15), value: isDropTargeted)
        // Files.app advertises audio/data/item — not always public.file-url.
        .onDrop(of: Self.dropTypes, delegate: WavetableDropDelegate(
            isTargeted: $isDropTargeted,
            onLoad: { url in
                guard onWavetableLoaded != nil else { return }
                onWavetableLoaded?(url)
                withAnimation { dropStatus = "Loaded \(url.deletingPathExtension().lastPathComponent)" }
                DispatchQueue.main.asyncAfter(deadline: .now() + 1.6) {
                    withAnimation { dropStatus = nil }
                }
            }
        ))
        .fileImporter(
            isPresented: $showWavetablePicker,
            allowedContentTypes: Self.wavetableTypes,
            onCompletion: { result in
                guard case .success(let url) = result else { return }
                let accessing = url.startAccessingSecurityScopedResource()
                defer { if accessing { url.stopAccessingSecurityScopedResource() } }
                onWavetableLoaded?(url)
            }
        )
    }

    private static let wavetableTypes: [UTType] = [
        .audio, .json,
        UTType(filenameExtension: "vital") ?? .data,
        UTType(filenameExtension: "vitaltable") ?? .data
    ]

    /// Broad set so Files / Finder drags are accepted (not just fileURL).
    static let dropTypes: [UTType] = {
        var types: [UTType] = [
            .fileURL, .audio, .wav, .aiff, .mp3, .mpeg4Audio,
            .json, .data, .item, .content
        ]
        if let t = UTType(filenameExtension: "vital") { types.append(t) }
        if let t = UTType(filenameExtension: "vitaltable") { types.append(t) }
        if let t = UTType(filenameExtension: "flac") { types.append(t) }
        return types
    }()

    static let wavetableExtensions: Set<String> = [
        "wav", "aif", "aiff", "flac", "caf", "mp3", "m4a",
        "vital", "vitaltable", "json"
    ]

    private func modName(_ suffix: String) -> String { "osc_\(oscNumber)_\(suffix)" }

    // 1. Level + Pan + Destination (title moved to vertical strip)
    private var colPower: some View {
        VStack(spacing: 0) {
            VitalKnobLabel("LEVEL / PAN")
                .frame(maxWidth: .infinity)
                .padding(.vertical, 5)
                .background(VitalColors.bodyHeading)

            VStack(spacing: 4) {
                VitalKnob(label: "LEVEL", value: $level, size: knobSize, color: VitalColors.accent, modDestination: modName("level"),
                          showsValue: true, compactValue: true)
                VitalKnob(label: "PAN", value: $pan, size: knobSize, color: VitalColors.accent, modDestination: modName("pan"),
                          minValue: -100, maxValue: 100, showsValue: true, compactValue: true)
            }
            .padding(.top, 6)

            Spacer(minLength: 4)

            HStack(spacing: 1) {
                ForEach(Array(destNames.enumerated()), id: \.offset) { idx, label in
                    Button { destination = idx } label: {
                        Text(label)
                            .font(.system(size: 6, weight: .bold))
                            .foregroundColor(destination == idx ? Color.black : VitalColors.labelText)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 4)
                            .background(destination == idx ? VitalColors.accent : VitalColors.bodyHeading)
                    }.buttonStyle(.plain)
                }
            }
        }
        .frame(width: 68)
    }

    // 2. Transpose + Tune
    private var colPitch: some View {
        VStack(spacing: 0) {
            VitalKnobLabel("PITCH")
                .frame(maxWidth: .infinity)
                .padding(.vertical, 5)
                .background(VitalColors.bodyHeading)

            VStack(spacing: 2) {
                VitalKnobLabel("TRANS")
                VStack(spacing: 0) {
                    Text(semitoneText)
                        .font(.system(size: 12, weight: .bold, design: .monospaced))
                    Text(octaveText.isEmpty ? " " : octaveText)
                        .font(.system(size: 8, weight: .semibold, design: .monospaced))
                }
                .foregroundColor(isOn ? VitalColors.accent : VitalColors.labelText)
                .frame(width: 90)
                .padding(.vertical, 2)
                .background(VitalColors.widgetBg).cornerRadius(3)
                .contentShape(Rectangle())
                // Slide up/down: one semitone every 8 pt. A plain tap changes nothing.
                .gesture(DragGesture(minimumDistance: 0)
                    .onChanged { g in
                        if transDragStart == nil || g.translation == .zero { transDragStart = semitones }
                        let steps = Int((-g.translation.height / 8).rounded())
                        setSemitones((transDragStart ?? semitones) + steps)
                    }
                    .onEnded { _ in transDragStart = nil }
                )

                HStack(spacing: 2) {
                    transposeButton("-12", step: -12)
                    transposeButton("-1", step: -1)
                    transposeButton("+1", step: 1)
                    transposeButton("+12", step: 12)
                }
            }
            .padding(.top, 4)

            VitalKnob(label: "TUNE", value: Binding(
                get: { tuneValue ?? tune },
                set: { tune = $0; onTuneChanged?($0) }
            ), size: knobSize, color: VitalColors.accent, modDestination: modName("tune"))
                .padding(.top, 6)
            Spacer(minLength: 0)
        }
        .frame(width: 100)
    }

    private func transposeButton(_ title: String, step: Int) -> some View {
        Button { setSemitones(semitones + step) } label: {
            Text(title)
                .font(.system(size: 8, weight: .bold, design: .monospaced))
                .foregroundColor(VitalColors.bodyText)
                .frame(width: 22, height: 22)
                .background(VitalColors.bodyHeading)
                .cornerRadius(2)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    // 3. Wavetable — width matches SMP waveform viewer (~220)
    private var colWave: some View {
        VStack(spacing: 0) {
            HStack(spacing: 0) {
                Button { waveform = max(0, waveform - 1) } label: {
                    Image(systemName: "chevron.left")
                        .font(.system(size: 9, weight: .semibold))
                        .foregroundColor(VitalColors.labelText)
                        .frame(width: 24, height: 22)
                }.buttonStyle(.plain)
                Spacer(minLength: 2)
                Text(wavetableName.isEmpty ? waveNames[min(waveform, waveNames.count - 1)] : wavetableName)
                    .font(.system(size: 9, weight: .semibold))
                    .foregroundColor(VitalColors.bodyText)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                    .truncationMode(.middle)
                Spacer(minLength: 2)
                Button { waveform = min(waveNames.count - 1, waveform + 1) } label: {
                    Image(systemName: "chevron.right")
                        .font(.system(size: 9, weight: .semibold))
                        .foregroundColor(VitalColors.labelText)
                        .frame(width: 24, height: 22)
                }.buttonStyle(.plain)
                if onEditWavetable != nil {
                    Button { onEditWavetable?() } label: {
                        Text("EDIT")
                            .font(.system(size: 8, weight: .bold))
                            .foregroundColor(VitalColors.accent)
                            .padding(.horizontal, 6).padding(.vertical, 3)
                            .background(VitalColors.widgetBg)
                            .cornerRadius(2)
                    }.buttonStyle(.plain)
                }
                if onWavetableLoaded != nil {
                    Button { showWavetablePicker = true } label: {
                        Image(systemName: "square.and.arrow.down")
                            .font(.system(size: 9))
                            .foregroundColor(VitalColors.accent.opacity(0.8))
                            .frame(width: 22, height: 22)
                    }.buttonStyle(.plain)
                }
            }
            .background(VitalColors.bodyHeading)

            HStack(spacing: 4) {
                Group {
                    if displayFrames.isEmpty {
                        WavetableView(waveShape: waveform,
                                      color: isOn ? VitalColors.accent : VitalColors.accentDim)
                    } else {
                        Wavetable3DView(frames: displayFrames,
                                        color: isOn ? VitalColors.accent : VitalColors.accentDim)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .opacity(isOn ? 1 : 0.4)

                VitalKnob(label: "WT POS", value: $waveFrame, size: 26, color: VitalColors.modTeal, modDestination: modName("wave_frame"))
            }
            .padding(.horizontal, 4)
            .padding(.vertical, 4)
            .frame(maxHeight: .infinity)
        }
        .frame(width: 260)
    }

    // 4. Unison — larger DETUNE knob like desktop
    private var colUnison: some View {
        VStack(spacing: 0) {
            VitalKnobLabel("UNISON")
                .frame(maxWidth: .infinity)
                .padding(.vertical, 5)
                .background(VitalColors.bodyHeading)

            HStack(spacing: 3) {
                Button { unisonVoices = max(1, unisonVoices - 1) } label: {
                    Text("−").font(.system(size: 12)).foregroundColor(VitalColors.labelText)
                        .frame(width: 20, height: 20).background(VitalColors.bodyHeading).cornerRadius(2)
                }.buttonStyle(.plain)
                Text("\(unisonVoices)v")
                    .font(.system(size: 10, weight: .bold))
                    .foregroundColor(VitalColors.bodyText).frame(width: 28)
                Button { unisonVoices = min(16, unisonVoices + 1) } label: {
                    Text("+").font(.system(size: 12)).foregroundColor(VitalColors.labelText)
                        .frame(width: 20, height: 20).background(VitalColors.bodyHeading).cornerRadius(2)
                }.buttonStyle(.plain)
            }
            .padding(.top, 8)

            HStack(alignment: .bottom, spacing: 14) {
                VStack(spacing: 1) {
                    VitalKnob(label: "DETUNE", value: $unisonDetune, size: 42, color: VitalColors.accent,
                              modDestination: modName("unison_detune"))
                    unisonPercent(unisonDetune)
                }
                if let unisonBlend {
                    VStack(spacing: 1) {
                        VitalKnob(label: "BLEND", value: unisonBlend, size: 30, color: VitalColors.accent,
                                  modDestination: modName("unison_blend"))
                        unisonPercent(unisonBlend.wrappedValue)
                    }
                }
            }
            .padding(.top, 6)
            Spacer(minLength: 0)
        }
        .frame(width: unisonBlend == nil ? 88 : 118)
    }

    private func unisonPercent(_ v: Float) -> some View {
        Text(percentLabel(v))
            .font(.system(size: 8, weight: .bold, design: .monospaced))
            .foregroundColor(VitalColors.accent)
            .fixedSize()
    }

    // 5. Phase — larger knob like desktop
    private var colPhase: some View {
        VStack(spacing: 0) {
            VitalKnobLabel("PHASE")
                .frame(maxWidth: .infinity)
                .padding(.vertical, 5)
                .background(VitalColors.bodyHeading)
            VitalKnob(label: "PHASE", value: $phase, size: 48, color: VitalColors.accent, modDestination: modName("phase"))
                .padding(.top, 14)
            Spacer(minLength: 0)
            if let directOut {
                Button { directOut.wrappedValue.toggle() } label: {
                    Text("DIRECT OUT")
                        .font(.system(size: 8, weight: .bold))
                        .foregroundColor(directOut.wrappedValue ? .black : VitalColors.labelText)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 6)
                        .background(directOut.wrappedValue ? VitalColors.accent : VitalColors.widgetBg)
                        .cornerRadius(3)
                }
                .buttonStyle(.plain)
                .padding(.horizontal, 5).padding(.bottom, 6)
            }
        }
        .frame(width: 78)
    }

    // 6. Spectral morph
    private var colSpectral: some View {
        VStack(spacing: 0) {
            VitalKnobLabel("SPECTRAL")
                .frame(maxWidth: .infinity)
                .padding(.vertical, 5)
                .background(VitalColors.bodyHeading)

            typeBrowser(names: spectralMorphNames, selected: $spectralMorphType, color: VitalColors.modTeal)
                .padding(.top, 4)
            VitalKnob(label: "AMT", value: $spectralMorphAmount, size: knobSize, color: VitalColors.modTeal, modDestination: modName("spectral_morph_amount"))
                .padding(.top, 4)
            Spacer(minLength: 0)
        }
        .frame(width: 88)
    }

    // 7. Distortion
    private var colDistortion: some View {
        VStack(spacing: 0) {
            VitalKnobLabel("DISTORT")
                .frame(maxWidth: .infinity)
                .padding(.vertical, 5)
                .background(VitalColors.bodyHeading)

            typeBrowser(names: distortionNames, selected: $distortionType, color: VitalColors.warmOrange)
                .padding(.top, 4)
            VitalKnob(label: "AMT", value: $distortionAmount, size: knobSize, color: VitalColors.warmOrange, modDestination: modName("distortion_amount"),
                      valueText: percentLabel(distortionAmount))
                .padding(.top, 4)
            Text(percentLabel(distortionAmount))
                .font(.system(size: 8, weight: .bold, design: .monospaced))
                .foregroundColor(VitalColors.warmOrange)
            Spacer(minLength: 0)
        }
        .frame(width: 88)
    }

    private func typeBrowser(names: [String], selected: Binding<Int>, color: Color) -> some View {
        HStack(spacing: 0) {
            Button { selected.wrappedValue = max(0, selected.wrappedValue - 1) } label: {
                Image(systemName: "chevron.left")
                    .font(.system(size: 8, weight: .bold))
                    .foregroundColor(VitalColors.labelText)
                    .frame(width: 16, height: 28)
            }.buttonStyle(.plain)
            Text(names[min(selected.wrappedValue, names.count - 1)])
                .font(.system(size: 8, weight: .bold))
                .foregroundColor(color)
                .frame(maxWidth: .infinity)
                .lineLimit(1)
                .minimumScaleFactor(0.5)
            Button { selected.wrappedValue = min(names.count - 1, selected.wrappedValue + 1) } label: {
                Image(systemName: "chevron.right")
                    .font(.system(size: 8, weight: .bold))
                    .foregroundColor(VitalColors.labelText)
                    .frame(width: 16, height: 28)
            }.buttonStyle(.plain)
        }
        .background(VitalColors.widgetBg)
        .cornerRadius(3)
        .padding(.horizontal, 4)
    }
}

/// Accepts Files.app / Finder drops and proposes `.copy` so iOS shows a green + instead of 🚫.
private struct WavetableDropDelegate: DropDelegate {
    @Binding var isTargeted: Bool
    let onLoad: (URL) -> Void

    func validateDrop(info: DropInfo) -> Bool {
        // Accept the drag session; extension filtering happens on load.
        // Files.app often omits public.file-url from the advertised types.
        // Mod-source drags (plain text) belong to the knobs, not the wavetable loader.
        !info.hasItemsConforming(to: [UTType.utf8PlainText])
    }

    func dropEntered(info: DropInfo) {
        isTargeted = true
    }

    func dropExited(info: DropInfo) {
        isTargeted = false
    }

    func dropUpdated(info: DropInfo) -> DropProposal? {
        DropProposal(operation: .copy)
    }

    func performDrop(info: DropInfo) -> Bool {
        isTargeted = false
        let providers = info.itemProviders(for: OscillatorSection.dropTypes)
        return Self.load(from: providers, onLoad: onLoad)
    }

    @discardableResult
    static func load(from providers: [NSItemProvider], onLoad: @escaping (URL) -> Void) -> Bool {
        guard let provider = providers.first else { return false }

        // Preferred: concrete file URL object (Files / Finder).
        if provider.canLoadObject(ofClass: URL.self) {
            _ = provider.loadObject(ofClass: URL.self) { object, _ in
                guard let url = object as? URL else { return }
                Self.persistAndDeliver(url: url, suggestedName: provider.suggestedName, onLoad: onLoad)
            }
            return true
        }

        // Try typed file representations in priority order.
        let typeIds = [
            UTType.fileURL.identifier,
            UTType.wav.identifier,
            UTType.aiff.identifier,
            UTType.audio.identifier,
            UTType.json.identifier,
            UTType.data.identifier,
            UTType.item.identifier
        ]
        if let typeId = typeIds.first(where: { provider.hasItemConformingToTypeIdentifier($0) }) {
            if typeId == UTType.fileURL.identifier {
                provider.loadItem(forTypeIdentifier: typeId, options: nil) { item, _ in
                    let url: URL?
                    if let u = item as? URL {
                        url = u
                    } else if let data = item as? Data {
                        url = URL(dataRepresentation: data, relativeTo: nil)
                    } else {
                        url = nil
                    }
                    guard let url else { return }
                    Self.persistAndDeliver(url: url, suggestedName: provider.suggestedName, onLoad: onLoad)
                }
            } else {
                provider.loadFileRepresentation(forTypeIdentifier: typeId) { url, _ in
                    guard let url else { return }
                    Self.persistAndDeliver(url: url, suggestedName: provider.suggestedName, onLoad: onLoad)
                }
            }
            return true
        }
        return false
    }

    private static func persistAndDeliver(url: URL, suggestedName: String?, onLoad: @escaping (URL) -> Void) {
        let accessing = url.startAccessingSecurityScopedResource()
        defer { if accessing { url.stopAccessingSecurityScopedResource() } }

        var ext = url.pathExtension.lowercased()
        if ext.isEmpty, let name = suggestedName {
            ext = (name as NSString).pathExtension.lowercased()
        }
        if !ext.isEmpty && !OscillatorSection.wavetableExtensions.contains(ext) {
            return
        }
        if ext.isEmpty { ext = "wav" }

        let dest = FileManager.default.temporaryDirectory
            .appendingPathComponent("vital-drop-\(UUID().uuidString).\(ext)")
        if FileManager.default.fileExists(atPath: dest.path) {
            try? FileManager.default.removeItem(at: dest)
        }
        var persisted = (try? FileManager.default.copyItem(at: url, to: dest)) != nil
        if !persisted, let data = try? Data(contentsOf: url) {
            persisted = (try? data.write(to: dest)) != nil
        }
        guard persisted else { return }
        DispatchQueue.main.async { onLoad(dest) }
    }
}

// MARK: - Sample section

struct SampleSection: View {
    @ObservedObject var engine: VitalAUViewModel

    var body: some View {
        sectionChrome {
            HStack(spacing: 0) {
                VitalVerticalTitle(
                    title: "SMP",
                    isOn: Binding(get: { engine.sampleOn }, set: { engine.setSampleOn($0) }),
                    color: VitalColors.accent,
                    compact: true
                )

                // Waveform viewer (desktop SMP center)
                SampleWaveformView(
                    samples: engine.sampleDisplayFrames,
                    color: VitalColors.accent,
                    active: engine.sampleOn
                )
                .frame(minWidth: 160, idealWidth: 220, maxWidth: 280)
                .frame(maxHeight: .infinity)
                .padding(.horizontal, 6)
                .padding(.vertical, 6)

                HStack(spacing: 14) {
                    VitalKnob(label: "LEVEL", value: Binding(
                        get: { engine.sampleLevel }, set: { engine.setSampleLevel($0) }
                    ), size: 36, color: VitalColors.accent, modDestination: "sample_level", showsValue: true)
                    VitalKnob(label: "PAN", value: Binding(
                        get: { engine.samplePan }, set: { engine.setSamplePan($0) }
                    ), size: 36, color: VitalColors.accent, modDestination: "sample_pan",
                       minValue: -100, maxValue: 100, showsValue: true)
                    Button {
                        engine.setSampleLoop(!engine.sampleLoop)
                    } label: {
                        Text("LOOP")
                            .font(.system(size: 9, weight: .bold))
                            .foregroundColor(engine.sampleLoop ? Color(white: 0.92) : VitalColors.labelText)
                            .padding(.horizontal, 8).padding(.vertical, 5)
                            .background(
                                RoundedRectangle(cornerRadius: 2)
                                    .fill(engine.sampleLoop ? VitalColors.accent.opacity(0.85) : Color(white: 0.11))
                                    .overlay(RoundedRectangle(cornerRadius: 2)
                                        .stroke(Color.white.opacity(0.08), lineWidth: 1))
                            )
                    }.buttonStyle(.plain)
                    VStack(spacing: 3) {
                        VitalKnobLabel("TRANS")
                        Text("\(Int(engine.sampleTranspose.rounded()))")
                            .font(.system(size: 11, weight: .bold, design: .monospaced))
                            .foregroundColor(VitalColors.bodyText)
                            .padding(.horizontal, 6).padding(.vertical, 3)
                            .background(VitalColors.widgetBg).cornerRadius(3)
                    }
                    .gesture(DragGesture(minimumDistance: 0)
                        .onChanged { g in
                            let delta = Float(-g.translation.height / 12)
                            engine.setSampleTranspose(max(-48, min(48, engine.sampleTranspose + delta * 0.05)))
                        }
                    )
                    Spacer(minLength: 0)
                }
                .padding(.trailing, 12)
                .padding(.vertical, 6)
            }
            .frame(height: 92)
        }
    }
}

// MARK: - Filter section

/// Serum-style slope / type, expressed with Vital's filter_N_style + filter_N_blend.
enum FilterSlope: Int, CaseIterable, Identifiable {
    case low6, low12, low18, low24, notch, band

    var id: Int { rawValue }

    var title: String {
        switch self {
        case .low6:  return "Low 6"
        case .low12: return "Low 12"
        case .low18: return "Low 18"
        case .low24: return "Low 24"
        case .notch: return "Notch"
        case .band:  return "Band"
        }
    }

    /// Vital filter_N_style: 0 = 12 dB, 1 = 24 dB, 2 = Notch Blend, 4 = B/P/N.
    var style: Int {
        switch self {
        case .low6, .low12:  return 0
        case .low18, .low24: return 1
        case .notch:         return 2
        case .band:          return 4
        }
    }

    /// BLEND value applied when the type is chosen (the knob stays editable).
    var presetBlend: Float {
        switch self {
        case .low6:  return 0.35   // soft push toward band-pass: gentler high roll-off
        case .notch: return 1.0    // centre of Notch Blend
        default:     return 0      // pure low-pass, or pure band in B/P/N
        }
    }

    /// Semitones added to the engine cutoff only (MG Low 18 match).
    var cutoffOffset: Float { self == .low18 ? 2.5 : 0 }

    /// Cutoff range shared by the knob label, the typed-Hz entry, the mod ring
    /// and the engine: 15.51318 MIDI (= 20 Hz) … 136.0 MIDI (~20 kHz).
    static let cutoffMinNote: Float = 15.51318
    static let cutoffMaxNote: Float = 136.0

    /// Engine cutoff (MIDI note, 15.51318…136) for the value shown on the panel.
    func engineCutoff(_ panelCutoff: Float) -> Float {
        min(Self.cutoffMaxNote, max(Self.cutoffMinNote, panelCutoff + cutoffOffset))
    }

    /// Best label for a style read from the engine or a .vital file.
    static func inferred(fromStyle style: Int) -> FilterSlope? {
        switch style {
        case 0: return .low12
        case 1: return .low24
        case 2: return .notch
        case 4: return .band
        default: return nil
        }
    }
}

/// One routing button (O1 / O2 / O3 / SMP / F1) in a filter panel.
struct FilterInputButton: Identifiable {
    let label: String
    let isOn: Bool
    let toggle: () -> Void

    var id: String { label }
}

/// 0…1 knob position → "20 Hz" … "20.0 kHz".
/// cutoff note = 15.51318 + (136 − 15.51318) * v, linear in v like the mod ring.
private func cutoffLabel(_ v: Float) -> String {
    let lo = Double(FilterSlope.cutoffMinNote)
    let hi = Double(FilterSlope.cutoffMaxNote)
    let note = lo + min(1, max(0, Double(v))) * (hi - lo)
    let hz = min(20000, max(20, 440 * pow(2, (note - 69) / 12)))
    if hz < 999.5 { return "\(Int(hz.rounded())) Hz" }
    return String(format: "%.1f kHz", hz / 1000)
}

/// Inverse of `cutoffLabel`: Hz typed by the user → knob 0…1.
private func cutoffKnobValue(fromHz hz: Double) -> Float {
    guard hz.isFinite else { return 0 }
    let lo = Double(FilterSlope.cutoffMinNote)
    let hi = Double(FilterSlope.cutoffMaxNote)
    if hz >= 20000 { return 1 }
    let clamped = max(20, hz)
    let note = 69 + 12 * log2(clamped / 440)
    return Float(min(1, max(0, (note - lo) / (hi - lo))))
}

/// KEYTRK knob 0…1 → −100 % … +100 %.
private func keytrackLabel(_ v: Float) -> String { percentLabel(v * 2 - 1) }

struct FilterSection: View {
    var filterNumber: Int = 1
    var accentColor: Color = VitalColors.warmOrange
    @Binding var isOn: Bool
    @Binding var cutoff: Float
    @Binding var resonance: Float
    @Binding var drive: Float
    @Binding var model: Int
    @Binding var blend: Float
    var knobSize: CGFloat = 32
    /// Optional KEYTRACK knob (0-1 → filter_N_keytrack -1…1).
    var keytrack: Binding<Float>? = nil
    /// Selected Serum slope / type (nil: the preset uses a style outside this list).
    var slope: FilterSlope? = nil
    var onSlope: (FilterSlope) -> Void = { _ in }
    var inputs: [FilterInputButton] = []

    var body: some View {
        sectionChrome {
            VStack(spacing: 0) {
                HStack(spacing: 6) {
                    powerLED(on: $isOn, color: accentColor)
                    Text("FILTER \(filterNumber)")
                        .font(.system(size: 10, weight: .bold)).tracking(1.2)
                        .foregroundColor(VitalColors.bodyText)
                    Spacer()
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 2) {
                            ForEach(Array(filterModelNames.enumerated()), id: \.offset) { idx, name in
                                Button { model = idx } label: {
                                    Text(name)
                                        .font(.system(size: 7, weight: .bold))
                                        .foregroundColor(model == idx ? VitalColors.rotaryBody : VitalColors.labelText)
                                        .padding(.horizontal, 4).padding(.vertical, 3)
                                        .background(model == idx ? accentColor : VitalColors.bodyHeading)
                                        .cornerRadius(2)
                                }.buttonStyle(.plain)
                            }
                        }
                    }
                }
                .padding(.horizontal, 8).padding(.vertical, 6)
                .background(VitalColors.bodyHeading)

                VStack(spacing: 5) {
                    slopeSelector
                    FilterCurveView(cutoff: cutoff, resonance: resonance, color: accentColor)
                        .frame(maxWidth: .infinity).frame(height: 60)
                        .opacity(isOn ? 1 : 0.45)
                    HStack(alignment: .top, spacing: 0) {
                        knobColumn(cutoffLabel(cutoff)) {
                            VitalKnob(label: "CUTOFF", value: $cutoff, size: knobSize, color: accentColor, modDestination: "filter_\(filterNumber)_cutoff",
                                      valueText: cutoffLabel(cutoff), minValue: 20, maxValue: 20000, unit: "Hz",
                                      textToValue: { cutoffKnobValue(fromHz: $0) })
                        }
                        Spacer(minLength: 2)
                        knobColumn(percentLabel(resonance)) {
                            VitalKnob(label: "RES", value: $resonance, size: knobSize, color: accentColor, modDestination: "filter_\(filterNumber)_resonance",
                                      valueText: percentLabel(resonance))
                        }
                        Spacer(minLength: 2)
                        knobColumn(percentLabel(drive)) {
                            VitalKnob(label: "DRIVE", value: $drive, size: knobSize, color: accentColor, modDestination: "filter_\(filterNumber)_drive",
                                      valueText: percentLabel(drive), minValue: 0, maxValue: 100, unit: "%",
                                      textToValue: { Float($0 / 100.0) })
                        }
                        Spacer(minLength: 2)
                        knobColumn(percentLabel(blend)) {
                            VitalKnob(label: "BLEND", value: $blend, size: knobSize, color: accentColor, modDestination: "filter_\(filterNumber)_blend",
                                      valueText: percentLabel(blend))
                        }
                        if let keytrack {
                            Spacer(minLength: 2)
                            knobColumn(keytrackLabel(keytrack.wrappedValue)) {
                                VitalKnob(label: "KEYTRK", value: keytrack, size: knobSize, color: accentColor, modDestination: "filter_\(filterNumber)_keytrack",
                                          valueText: keytrackLabel(keytrack.wrappedValue), minValue: -100, maxValue: 100, unit: "%")
                            }
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, 2)
                    if !inputs.isEmpty {
                        inputRow
                    }
                }
                .padding(8)
            }
        }
    }

    /// Knob with its numeric readout underneath.
    private func knobColumn<Knob: View>(_ readout: String, @ViewBuilder knob: () -> Knob) -> some View {
        VStack(spacing: 2) {
            knob()
            Text(readout)
                .font(.system(size: 8, weight: .bold, design: .monospaced))
                .foregroundColor(VitalColors.bodyText)
                .lineLimit(1)
                .minimumScaleFactor(0.6)
        }
        .frame(minWidth: 34, maxWidth: 44)
    }

    /// < Low 6 | Low 12 | Low 18 | Low 24 | Notch | Band >
    private var slopeSelector: some View {
        ScrollViewReader { proxy in
            HStack(spacing: 2) {
                slopeArrow("chevron.left", step: -1)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 2) {
                        ForEach(FilterSlope.allCases) { item in
                            Button { onSlope(item) } label: {
                                Text(item.title)
                                    .font(.system(size: 8, weight: .bold))
                                    .fixedSize()
                                    .foregroundColor(slope == item ? VitalColors.rotaryBody : VitalColors.labelText)
                                    .padding(.horizontal, 5).padding(.vertical, 4)
                                    .background(slope == item ? accentColor : VitalColors.bodyHeading)
                                    .cornerRadius(2)
                            }
                            .buttonStyle(.plain)
                            .id(item.id)
                        }
                    }
                }
                slopeArrow("chevron.right", step: 1)
            }
            .onChange(of: slope) { selected in
                if let selected { proxy.scrollTo(selected.id) }
            }
        }
        .background(VitalColors.widgetBg)
        .cornerRadius(3)
    }

    private func slopeArrow(_ icon: String, step: Int) -> some View {
        Button {
            let all = FilterSlope.allCases
            let current = slope?.rawValue ?? (step > 0 ? -1 : all.count)
            let next = (current + step + all.count) % all.count
            onSlope(all[next])
        } label: {
            Image(systemName: icon)
                .font(.system(size: 8, weight: .bold))
                .foregroundColor(VitalColors.labelText)
                .frame(width: 18, height: 20)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private var inputRow: some View {
        HStack(spacing: 3) {
            ForEach(inputs) { input in
                Button(action: input.toggle) {
                    Text(input.label)
                        .font(.system(size: 8, weight: .bold))
                        .foregroundColor(input.isOn ? VitalColors.rotaryBody : VitalColors.labelText)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 4)
                        .background(input.isOn ? accentColor : VitalColors.bodyHeading)
                        .cornerRadius(2)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
    }
}

// MARK: - Right column: ENV / LFO / Random panels

struct ModulationSidePanel: View {
    @ObservedObject var engine: VitalAUViewModel
    @State private var envTab = 0
    @State private var lfoTab = 0
    @State private var lfoShapeToken = 0
    @State private var lfoGridSnap = false
    @State private var lfoSmoothOn = false
    @State private var randomTab = 0

    var body: some View {
        VStack(spacing: 5) {
            envPanel
            lfoPanel
            randomPanel
        }
    }

    // ENV 1-6
    private var envPanel: some View {
        sectionChrome {
            VStack(spacing: 0) {
                HStack(spacing: 2) {
                    ForEach(0..<6, id: \.self) { i in
                        Button { envTab = i } label: {
                            Text("ENV \(i + 1)")
                                .font(.system(size: 8, weight: .bold))
                                .foregroundColor(envTab == i ? VitalColors.rotaryBody : VitalColors.labelText)
                                .padding(.horizontal, 5).padding(.vertical, 4)
                                .background(envTab == i ? VitalColors.modTeal : VitalColors.bodyHeading)
                                .cornerRadius(2)
                        }.buttonStyle(.plain)
                        .modSourceDrag("env_\(i + 1)")
                        .modTapArm("env_\(i + 1)")
                    }
                    Spacer()
                    AUModLinkButton(source: "env_\(envTab + 1)")
                }
                .padding(.horizontal, 8).padding(.vertical, 6)
                .background(VitalColors.bodyHeading)

                let stages = envStages(envTab)
                VStack(spacing: 8) {
                    EnvelopeShapeView(
                        delay: 0,
                        attack: stages.attack.wrappedValue,
                        hold: stages.hold.wrappedValue,
                        decay: stages.decay.wrappedValue,
                        sustain: stages.sustain.wrappedValue,
                        release: stages.release.wrappedValue,
                        decayPower: engine.envDecayPower[safe: envTab] ?? 0,
                        color: VitalColors.modTeal
                    )
                    .frame(height: 78)

                    HStack(spacing: 0) {
                        VitalKnob(label: "ATK", value: stages.attack, size: 34, color: VitalColors.modTeal, modDestination: "env_\(envTab + 1)_attack",
                                  valueText: Self.envTimeText(stages.attack.wrappedValue, maxRaw: Self.envTimeMax),
                                  minValue: 0, maxValue: 32, unit: "s", showsValue: true,
                                  textToValue: { Self.envTimeValue(seconds: $0, maxRaw: Self.envTimeMax) })
                        Spacer(minLength: 4)
                        VitalKnob(label: "HLD", value: stages.hold, size: 34, color: VitalColors.modTeal, modDestination: "env_\(envTab + 1)_hold",
                                  valueText: Self.envTimeText(stages.hold.wrappedValue, maxRaw: Self.envHoldMax),
                                  minValue: 0, maxValue: 4, unit: "s", showsValue: true,
                                  textToValue: { Self.envTimeValue(seconds: $0, maxRaw: Self.envHoldMax) })
                        Spacer(minLength: 4)
                        VitalKnob(label: "DEC", value: stages.decay, size: 34, color: VitalColors.modTeal, modDestination: "env_\(envTab + 1)_decay",
                                  valueText: Self.envTimeText(stages.decay.wrappedValue, maxRaw: Self.envTimeMax),
                                  minValue: 0, maxValue: 32, unit: "s", showsValue: true,
                                  textToValue: { Self.envTimeValue(seconds: $0, maxRaw: Self.envTimeMax) })
                        Spacer(minLength: 4)
                        VitalKnob(label: "SUS", value: stages.sustain, size: 34, color: VitalColors.modTeal, modDestination: "env_\(envTab + 1)_sustain",
                                  showsValue: true)
                        Spacer(minLength: 4)
                        VitalKnob(label: "REL", value: stages.release, size: 34, color: VitalColors.modTeal, modDestination: "env_\(envTab + 1)_release",
                                  valueText: Self.envTimeText(stages.release.wrappedValue, maxRaw: Self.envTimeMax),
                                  minValue: 0, maxValue: 32, unit: "s", showsValue: true,
                                  textToValue: { Self.envTimeValue(seconds: $0, maxRaw: Self.envTimeMax) })
                        Spacer(minLength: 4)
                        VitalKnob(label: "CURVE", value: Binding(
                            get: { min(1, max(0, ((engine.envDecayPower[safe: envTab] ?? 0) + 6) / 12)) },
                            set: { engine.setEnvDecayPower(envTab, $0 * 12 - 6) }
                        ), size: 34, color: VitalColors.warmOrange, minValue: -6, maxValue: 6, showsValue: true)
                    }
                    .padding(.horizontal, 4)
                }
                .padding(10)
            }
        }
    }

    /// Vital's real envelope ranges: attack/decay/release raw 0…2.37842 (time = raw⁴ s,
    /// i.e. up to ~32 s), hold raw 0…1.41421. Knobs stay normalised 0…1.
    private static let envTimeMax: Float = 2.37842
    private static let envHoldMax: Float = 1.4142135

    /// Knob 0…1 → real stage time (raw⁴ seconds), e.g. "250 ms" or "1.20 s".
    private static func envTimeText(_ knob: Float, maxRaw: Float) -> String {
        let seconds = pow(Double(knob) * Double(maxRaw), 4)
        if seconds < 1 { return "\(Int((seconds * 1000).rounded())) ms" }
        return seconds < 10 ? String(format: "%.2f s", seconds) : String(format: "%.1f s", seconds)
    }

    /// Number typed by the user → knob 0…1. Up to 32 it is seconds; above 32 it is
    /// milliseconds, as in Serum ("246" → 0.246 s).
    private static func envTimeValue(seconds: Double, maxRaw: Float) -> Float {
        let s = seconds > 32 ? seconds / 1000 : seconds
        return Float(pow(max(0, s), 0.25)) / maxRaw
    }

    private func envStages(_ i: Int) -> (
        attack: Binding<Float>, hold: Binding<Float>,
        decay: Binding<Float>, sustain: Binding<Float>, release: Binding<Float>
    ) {
        let raw = envStagesRaw(i)
        func scaled(_ b: Binding<Float>, _ maxValue: Float) -> Binding<Float> {
            Binding(
                get: { min(1, max(0, b.wrappedValue / maxValue)) },
                set: { b.wrappedValue = min(1, max(0, $0)) * maxValue }
            )
        }
        return (
            scaled(raw.attack, Self.envTimeMax),
            scaled(raw.hold, Self.envHoldMax),
            scaled(raw.decay, Self.envTimeMax),
            raw.sustain,
            scaled(raw.release, Self.envTimeMax)
        )
    }

    private func envStagesRaw(_ i: Int) -> (
        attack: Binding<Float>, hold: Binding<Float>,
        decay: Binding<Float>, sustain: Binding<Float>, release: Binding<Float>
    ) {
        switch i {
        case 1: return (
            Binding(get: { engine.env2Attack }, set: { engine.setEnv2Attack($0) }),
            Binding(get: { engine.env2Hold }, set: { engine.setEnv2Hold($0) }),
            Binding(get: { engine.env2Decay }, set: { engine.setEnv2Decay($0) }),
            Binding(get: { engine.env2Sustain }, set: { engine.setEnv2Sustain($0) }),
            Binding(get: { engine.env2Release }, set: { engine.setEnv2Release($0) })
        )
        case 2: return (
            Binding(get: { engine.env3Attack }, set: { engine.setEnv3Attack($0) }),
            Binding(get: { engine.env3Hold }, set: { engine.setEnv3Hold($0) }),
            Binding(get: { engine.env3Decay }, set: { engine.setEnv3Decay($0) }),
            Binding(get: { engine.env3Sustain }, set: { engine.setEnv3Sustain($0) }),
            Binding(get: { engine.env3Release }, set: { engine.setEnv3Release($0) })
        )
        case 3: return (
            Binding(get: { engine.env4Attack }, set: { engine.setEnv4Attack($0) }),
            Binding(get: { engine.env4Hold }, set: { engine.setEnv4Hold($0) }),
            Binding(get: { engine.env4Decay }, set: { engine.setEnv4Decay($0) }),
            Binding(get: { engine.env4Sustain }, set: { engine.setEnv4Sustain($0) }),
            Binding(get: { engine.env4Release }, set: { engine.setEnv4Release($0) })
        )
        case 4: return (
            Binding(get: { engine.env5Attack }, set: { engine.setEnv5Attack($0) }),
            Binding(get: { engine.env5Hold }, set: { engine.setEnv5Hold($0) }),
            Binding(get: { engine.env5Decay }, set: { engine.setEnv5Decay($0) }),
            Binding(get: { engine.env5Sustain }, set: { engine.setEnv5Sustain($0) }),
            Binding(get: { engine.env5Release }, set: { engine.setEnv5Release($0) })
        )
        case 5: return (
            Binding(get: { engine.env6Attack }, set: { engine.setEnv6Attack($0) }),
            Binding(get: { engine.env6Hold }, set: { engine.setEnv6Hold($0) }),
            Binding(get: { engine.env6Decay }, set: { engine.setEnv6Decay($0) }),
            Binding(get: { engine.env6Sustain }, set: { engine.setEnv6Sustain($0) }),
            Binding(get: { engine.env6Release }, set: { engine.setEnv6Release($0) })
        )
        default: return (
            Binding(get: { engine.env1Attack }, set: { engine.setEnv1Attack($0) }),
            Binding(get: { engine.env1Hold }, set: { engine.setEnv1Hold($0) }),
            Binding(get: { engine.env1Decay }, set: { engine.setEnv1Decay($0) }),
            Binding(get: { engine.env1Sustain }, set: { engine.setEnv1Sustain($0) }),
            Binding(get: { engine.env1Release }, set: { engine.setEnv1Release($0) })
        )
        }
    }

    // LFO 1-8
    private var lfoPanel: some View {
        sectionChrome {
            VStack(spacing: 0) {
                HStack(spacing: 4) {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 2) {
                        ForEach(0..<8, id: \.self) { i in
                            Button { lfoTab = i; lfoSmoothOn = engine.lfoSmooth(index: i) } label: {
                                Text("LFO \(i + 1)")
                                    .font(.system(size: 8, weight: .bold))
                                    .foregroundColor(lfoTab == i ? VitalColors.rotaryBody : VitalColors.labelText)
                                    .padding(.horizontal, 5).padding(.vertical, 4)
                                    .background(lfoTab == i ? VitalColors.modTeal : VitalColors.bodyHeading)
                                    .cornerRadius(2)
                            }.buttonStyle(.plain)
                            .modSourceDrag("lfo_\(i + 1)")
                            .modTapArm("lfo_\(i + 1)")
                        }
                    }
                }
                    AUModLinkButton(source: "lfo_\(lfoTab + 1)")
                }
                .padding(.horizontal, 8).padding(.vertical, 6)
                .background(VitalColors.bodyHeading)

                VStack(spacing: 6) {
                    AULfoShapeView(viewModel: engine, lfoIndex: lfoTab, color: VitalColors.modTeal,
                                 reloadToken: lfoShapeToken, gridSnap: lfoGridSnap)
                        .frame(height: 64)
                    HStack(spacing: 2) {
                        ForEach([("TRI", 1), ("SIN", 3), ("SQ", 2), ("SAW", 4)], id: \.1) { name, shape in
                            Button {
                                _ = engine.initLfoShape(index: lfoTab, shape: shape)
                                lfoSmoothOn = engine.lfoSmooth(index: lfoTab)
                                lfoShapeToken += 1
                            } label: {
                                Text(name)
                                    .font(.system(size: 7, weight: .bold))
                                    .foregroundColor(VitalColors.labelText)
                                    .padding(.horizontal, 4).padding(.vertical, 3)
                                    .background(VitalColors.bodyHeading)
                                    .cornerRadius(2)
                            }.buttonStyle(.plain)
                        }
                        Button {
                            lfoSmoothOn.toggle()
                            _ = engine.setLfoSmooth(index: lfoTab, enabled: lfoSmoothOn)
                            lfoShapeToken += 1
                        } label: {
                            Text("SMOOTH")
                                .font(.system(size: 7, weight: .bold))
                                .foregroundColor(lfoSmoothOn ? .black : VitalColors.labelText)
                                .padding(.horizontal, 4).padding(.vertical, 3)
                                .background(lfoSmoothOn ? VitalColors.modTeal : VitalColors.bodyHeading)
                                .cornerRadius(2)
                        }.buttonStyle(.plain)
                        Button {
                            lfoGridSnap.toggle()
                        } label: {
                            Text("GRID")
                                .font(.system(size: 7, weight: .bold))
                                .foregroundColor(lfoGridSnap ? .black : VitalColors.labelText)
                                .padding(.horizontal, 4).padding(.vertical, 3)
                                .background(lfoGridSnap ? VitalColors.modTeal : VitalColors.bodyHeading)
                                .cornerRadius(2)
                        }.buttonStyle(.plain)
                        Button {
                            AULfoShapeClipboard.data = engine.lfoStateJSON(index: lfoTab)
                        } label: {
                            Text("CPY")
                                .font(.system(size: 7, weight: .bold))
                                .foregroundColor(VitalColors.labelText)
                                .padding(.horizontal, 4).padding(.vertical, 3)
                                .background(VitalColors.bodyHeading)
                                .cornerRadius(2)
                        }.buttonStyle(.plain)
                        Button {
                            guard let data = AULfoShapeClipboard.data else { return }
                            _ = engine.setLfoStateJSON(index: lfoTab, data: data)
                            lfoSmoothOn = engine.lfoSmooth(index: lfoTab)
                            lfoShapeToken += 1
                        } label: {
                            Text("PST")
                                .font(.system(size: 7, weight: .bold))
                                .foregroundColor(AULfoShapeClipboard.data == nil ? VitalColors.labelText.opacity(0.4) : VitalColors.labelText)
                                .padding(.horizontal, 4).padding(.vertical, 3)
                                .background(VitalColors.bodyHeading)
                                .cornerRadius(2)
                        }.buttonStyle(.plain)
                        Spacer(minLength: 0)
                    }
                    HStack(alignment: .top, spacing: 0) {
                        lfoRateKnob
                        Spacer(minLength: 8)
                        VitalKnob(label: "PHASE", value: Binding(
                            get: { engine.lfoPhases[safe: lfoTab] ?? 0 },
                            set: { engine.setLfoPhase(lfoTab, $0) }
                        ), size: 32, color: VitalColors.modTeal, modDestination: "lfo_\(lfoTab + 1)_phase")
                        Spacer(minLength: 8)
                        VitalKnob(label: "AMT", value: Binding(
                            get: { engine.lfoAmounts[safe: lfoTab] ?? 0 },
                            set: { engine.setLfoAmount(lfoTab, $0) }
                        ), size: 32, color: VitalColors.modTeal)
                        Spacer(minLength: 8)
                        lfoSyncTypeSelector
                    }
                    .padding(.horizontal, 4)
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 2) {
                            ForEach(Array(["SEC", "TEMPO", "DOT", "TRIP", "KEY"].enumerated()), id: \.offset) { idx, name in
                                Button { engine.setLfoSync(lfoTab, idx) } label: {
                                    Text(name)
                                        .font(.system(size: 7, weight: .bold))
                                        .foregroundColor((engine.lfoSyncs[safe: lfoTab] ?? 1) == idx ? .black : VitalColors.labelText)
                                        .padding(.horizontal, 4).padding(.vertical, 3)
                                        .background((engine.lfoSyncs[safe: lfoTab] ?? 1) == idx ? VitalColors.modTeal : VitalColors.bodyHeading)
                                        .cornerRadius(2)
                                }.buttonStyle(.plain)
                            }
                        }
                    }
                    lfoTempoRow
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 2) {
                            ForEach(Array(VitalAUViewModel.lfoTargetNames.enumerated()), id: \.offset) { idx, name in
                                Button { engine.setLfoTarget(lfoTab, idx) } label: {
                                    Text(name)
                                        .font(.system(size: 7, weight: .bold))
                                        .foregroundColor((engine.lfoTargets[safe: lfoTab] ?? 0) == idx ? .black : VitalColors.labelText)
                                        .padding(.horizontal, 4).padding(.vertical, 3)
                                        .background((engine.lfoTargets[safe: lfoTab] ?? 0) == idx ? VitalColors.modTeal : VitalColors.bodyHeading)
                                        .cornerRadius(2)
                                }.buttonStyle(.plain)
                            }
                        }
                    }
                }
                .padding(8)
            }
        }
    }

    /// RATE with its readout: Hz in SEC mode; otherwise the division (or KEY) that
    /// actually sets the speed, since lfo_N_frequency is unused there.
    private var lfoRateKnob: some View {
        let rate = engine.lfoRates[safe: lfoTab] ?? 0.25
        let sync = engine.lfoSyncs[safe: lfoTab] ?? 1
        let isHz = sync == 0
        let text: String
        if isHz {
            text = Self.lfoHzText(rate)
        } else if sync == 4 {
            text = "KEY"
        } else {
            let tempo = engine.lfoTempos[safe: lfoTab] ?? 8
            let name = VitalAUViewModel.tempoNames[safe: tempo] ?? ""
            text = name + (sync == 2 ? " D" : (sync == 3 ? " T" : ""))
        }
        let toValue: ((Double) -> Float)? = isHz
            ? { hz in Float((log2(max(hz, 1.0 / 128.0)) + 7) / 16) }
            : nil
        return VitalKnob(label: "RATE", value: Binding(
            get: { engine.lfoRates[safe: lfoTab] ?? 0.25 },
            set: { engine.setLfoRate(lfoTab, $0) }
        ), size: 32, color: VitalColors.modTeal, modDestination: "lfo_\(lfoTab + 1)_frequency",
           valueText: text, minValue: isHz ? 0.0078125 : 0, maxValue: isHz ? 512 : 1,
           unit: isHz ? "Hz" : "", showsValue: true, textToValue: toValue)
    }

    /// lfo_N_frequency is log2(Hz): knob 0…1 → 2^(-7…9).
    private static func lfoHzText(_ knob: Float) -> String {
        let hz = pow(2.0, Double(knob) * 16.0 - 7.0)
        if hz < 1 { return String(format: "%.3f Hz", hz) }
        if hz < 10 { return String(format: "%.2f Hz", hz) }
        return String(format: hz < 100 ? "%.1f Hz" : "%.0f Hz", hz)
    }

    /// TRIG / ENV / FREE → lfo_N_sync_type 0 / 2 / 1.
    private var lfoSyncTypeSelector: some View {
        let current = engine.lfoSyncTypes[safe: lfoTab] ?? 0
        return HStack(spacing: 2) {
            ForEach([0, 2, 1], id: \.self) { type in
                Button { engine.setLfoSyncType(lfoTab, type) } label: {
                    Text(["TRIG", "FREE", "ENV"][type])
                        .font(.system(size: 7, weight: .bold))
                        .foregroundColor(current == type ? .black : VitalColors.labelText)
                        .padding(.horizontal, 4).padding(.vertical, 3)
                        .background(current == type ? VitalColors.modTeal : VitalColors.bodyHeading)
                        .cornerRadius(2)
                }.buttonStyle(.plain)
            }
        }
        .fixedSize()
    }

    /// lfo_N_tempo — only meaningful when the LFO is in a tempo mode (TEMPO / DOT / TRIP).
    @ViewBuilder
    private var lfoTempoRow: some View {
        let sync = engine.lfoSyncs[safe: lfoTab] ?? 1
        if sync >= 1 && sync <= 3 {
            HStack(spacing: 0) {
                tempoStepper(label: "TEMPO", names: VitalAUViewModel.tempoNames,
                             value: engine.lfoTempos[safe: lfoTab] ?? 8,
                             color: VitalColors.modTeal) { engine.setLfoTempo(lfoTab, $0) }
                Spacer(minLength: 0)
            }
        }
    }

    // Random 1-4
    private var randomPanel: some View {
        sectionChrome {
            VStack(spacing: 0) {
                HStack(spacing: 2) {
                    ForEach(0..<4, id: \.self) { i in
                        Button { randomTab = i } label: {
                            Text("RND \(i + 1)")
                                .font(.system(size: 8, weight: .bold))
                                .foregroundColor(randomTab == i ? VitalColors.rotaryBody : VitalColors.labelText)
                                .padding(.horizontal, 5).padding(.vertical, 4)
                                .background(randomTab == i ? VitalColors.warmOrange : VitalColors.bodyHeading)
                                .cornerRadius(2)
                        }.buttonStyle(.plain)
                        .modSourceDrag("random_\(i + 1)")
                        .modTapArm("random_\(i + 1)")
                    }
                    Spacer()
                    AUModLinkButton(source: "random_\(randomTab + 1)")
                }
                .padding(.horizontal, 8).padding(.vertical, 6)
                .background(VitalColors.bodyHeading)

                HStack(spacing: 8) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("STYLE")
                            .font(.system(size: 7)).foregroundColor(VitalColors.labelText)
                        HStack(spacing: 0) {
                            Button {
                                engine.setRandomStyle(randomTab, max(0, (engine.randomStyle[safe: randomTab] ?? 0) - 1))
                            } label: {
                                Image(systemName: "chevron.left").font(.system(size: 8))
                                    .foregroundColor(VitalColors.labelText).frame(width: 18, height: 22)
                            }.buttonStyle(.plain)
                            Text(randomStyleNames[min(engine.randomStyle[safe: randomTab] ?? 0, randomStyleNames.count - 1)])
                                .font(.system(size: 9, weight: .bold))
                                .foregroundColor(VitalColors.warmOrange)
                                .frame(minWidth: 56)
                            Button {
                                engine.setRandomStyle(randomTab, min(randomStyleNames.count - 1, (engine.randomStyle[safe: randomTab] ?? 0) + 1))
                            } label: {
                                Image(systemName: "chevron.right").font(.system(size: 8))
                                    .foregroundColor(VitalColors.labelText).frame(width: 18, height: 22)
                            }.buttonStyle(.plain)
                        }
                        .background(VitalColors.widgetBg).cornerRadius(3)
                    }
                    VitalKnob(label: "RATE", value: Binding(
                        get: { engine.randomRate[safe: randomTab] ?? 0.25 },
                        set: { engine.setRandomRate(randomTab, $0) }
                    ), size: 32, color: VitalColors.warmOrange, modDestination: "random_\(randomTab + 1)_frequency")
                    Spacer()
                }
                .padding(10)
            }
        }
    }
}

extension Array {
    subscript(safe index: Int) -> Element? {
        indices.contains(index) ? self[index] : nil
    }
}

// MARK: - FX effect row

// MARK: - Matrix tab

struct MatrixTab: View {
    @ObservedObject var engine: VitalAUViewModel
    var body: some View { AUModMatrixView(engine: engine) }
}

// MARK: - Advanced tab

struct AdvancedTab: View {
    @ObservedObject var engine: VitalAUViewModel

    var body: some View {
        VStack(spacing: 10) {
            sectionChrome {
                VStack(spacing: 0) {
                    Text("VOICE")
                        .font(.system(size: 10, weight: .bold)).tracking(1.2)
                        .foregroundColor(VitalColors.bodyText)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 10).padding(.vertical, 7)
                        .background(VitalColors.bodyHeading)

                    HStack(spacing: 16) {
                        VStack(spacing: 4) {
                            Text("POLY").font(.system(size: 8)).foregroundColor(VitalColors.labelText)
                            HStack(spacing: 4) {
                                Button { engine.setPolyphony(engine.polyphony - 1) } label: {
                                    Text("−").frame(width: 22, height: 22)
                                        .background(VitalColors.bodyHeading).cornerRadius(3)
                                }.buttonStyle(.plain)
                                Text("\(engine.polyphony)")
                                    .font(.system(size: 12, weight: .bold, design: .monospaced))
                                    .foregroundColor(VitalColors.bodyText).frame(width: 28)
                                Button { engine.setPolyphony(engine.polyphony + 1) } label: {
                                    Text("+").frame(width: 22, height: 22)
                                        .background(VitalColors.bodyHeading).cornerRadius(3)
                                }.buttonStyle(.plain)
                            }
                        }
                        Button { engine.setLegato(!engine.legato) } label: {
                            Text("LEGATO")
                                .font(.system(size: 10, weight: .bold))
                                .foregroundColor(engine.legato ? .black : VitalColors.labelText)
                                .padding(.horizontal, 10).padding(.vertical, 8)
                                .background(engine.legato ? VitalColors.accent : VitalColors.bodyHeading)
                                .cornerRadius(4)
                        }.buttonStyle(.plain)

                        VitalKnob(label: "GLIDE", value: Binding(
                            get: { engine.glide }, set: { engine.setGlide($0) }
                        ), size: 34, color: VitalColors.accent, modDestination: "portamento_time")

                        VitalKnob(label: "PB RANGE", value: Binding(
                            get: { engine.pitchBendRange / 48 },
                            set: { engine.setPitchBendRange($0 * 48) }
                        ), size: 34, color: VitalColors.warmOrange, minValue: 0, maxValue: 48, unit: "st")

                        VStack(spacing: 4) {
                            Text("OVERSAMPLE")
                                .font(.system(size: 8)).foregroundColor(VitalColors.labelText)
                            HStack(spacing: 2) {
                                ForEach(Array(["1×", "2×", "4×", "8×"].enumerated()), id: \.offset) { idx, label in
                                    Button { engine.setOversampling(idx) } label: {
                                        Text(label)
                                            .font(.system(size: 10, weight: .bold))
                                            .foregroundColor(engine.oversampling == idx ? .black : VitalColors.labelText)
                                            .frame(width: 30, height: 24)
                                            .background(engine.oversampling == idx ? VitalColors.accent : VitalColors.bodyHeading)
                                            .cornerRadius(3)
                                    }.buttonStyle(.plain)
                                }
                            }
                        }
                        Spacer()
                    }
                    .padding(12)
                }
            }

            ForEach(1...3, id: \.self) { osc in
                oscAdvanced(osc)
            }
        }
    }

    private func oscAdvanced(_ n: Int) -> some View {
        let i = n - 1
        return sectionChrome {
            VStack(spacing: 0) {
                Text("OSC \(n) ADVANCED")
                    .font(.system(size: 10, weight: .bold)).tracking(1.2)
                    .foregroundColor(VitalColors.bodyText)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 10).padding(.vertical, 7)
                    .background(VitalColors.bodyHeading)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 16) {
                        VitalKnob(label: "DETUNE PWR", value: Binding(
                            get: {
                                switch n {
                                case 2: return engine.osc2DetunePower
                                case 3: return engine.osc3DetunePower
                                default: return engine.osc1DetunePower
                                }
                            },
                            set: {
                                switch n {
                                case 2: engine.setOsc2DetunePower($0)
                                case 3: engine.setOsc3DetunePower($0)
                                default: engine.setOsc1DetunePower($0)
                                }
                            }
                        ), size: 34, color: VitalColors.accent, modDestination: "osc_\(n)_detune_power")
                        VitalKnob(label: "RND PHASE", value: Binding(
                            get: {
                                switch n {
                                case 2: return engine.osc2RandomPhase
                                case 3: return engine.osc3RandomPhase
                                default: return engine.osc1RandomPhase
                                }
                            },
                            set: {
                                switch n {
                                case 2: engine.setOsc2RandomPhase($0)
                                case 3: engine.setOsc3RandomPhase($0)
                                default: engine.setOsc1RandomPhase($0)
                                }
                            }
                        ), size: 34, color: VitalColors.modTeal, modDestination: "osc_\(n)_random_phase")
                        VStack(spacing: 1) {
                            VitalKnob(label: "UNI BLEND", value: Binding(
                                get: { engine.oscUnisonBlend[i] },
                                set: { engine.setOscUnisonBlend(i, $0) }
                            ), size: 34, color: VitalColors.accent, modDestination: "osc_\(n)_unison_blend")
                            Text(percentLabel(engine.oscUnisonBlend[i]))
                                .font(.system(size: 8, weight: .bold, design: .monospaced))
                                .foregroundColor(VitalColors.accent)
                        }
                        VitalKnob(label: "ST SPREAD", value: Binding(
                            get: { engine.oscStereoSpread[i] },
                            set: { engine.setOscStereoSpread(i, $0) }
                        ), size: 34, color: VitalColors.accent, modDestination: "osc_\(n)_stereo_spread")
                        VitalKnob(label: "DET RANGE", value: Binding(
                            get: { engine.oscDetuneRange[i] / 48 },
                            set: { engine.setOscDetuneRange(i, $0 * 48) }
                        ), size: 34, color: VitalColors.accent, modDestination: "osc_\(n)_detune_range",
                           minValue: 0, maxValue: 48, unit: "st")
                        stackStylePicker(i)
                    }
                    .padding(12)
                }
            }
        }
    }

    private func stackStylePicker(_ i: Int) -> some View {
        let names = VitalAUViewModel.stackStyleNames
        let cur = min(max(engine.oscStackStyle[i], 0), names.count - 1)
        return VStack(spacing: 4) {
            VitalKnobLabel("STACK")
            HStack(spacing: 0) {
                Button { engine.setOscStackStyle(i, cur - 1) } label: {
                    Image(systemName: "chevron.left").font(.system(size: 8))
                        .foregroundColor(VitalColors.labelText).frame(width: 20, height: 24)
                }.buttonStyle(.plain)
                Text(names[cur])
                    .font(.system(size: 9, weight: .bold))
                    .foregroundColor(VitalColors.accent)
                    .frame(minWidth: 52)
                Button { engine.setOscStackStyle(i, cur + 1) } label: {
                    Image(systemName: "chevron.right").font(.system(size: 8))
                        .foregroundColor(VitalColors.labelText).frame(width: 20, height: 24)
                }.buttonStyle(.plain)
            }
            .background(VitalColors.widgetBg).cornerRadius(3)
        }
    }
}

// MARK: - Modulation connection model

struct ModConnection: Identifiable, Equatable {
    let id = UUID()
    var source: String
    var destination: String
    var amount: Float
    var bipolar: Bool = false
    var stereo: Bool = false
    var bypass: Bool = false
    var power: Float = 0
    var index: Int = 0

    var routeKey: String { source + ">" + destination }

    /// "+50 %" label used by the knob rings.
    var amountPercentText: String {
        let p = Int((amount * 100).rounded())
        return p > 0 ? "+\(p) %" : "\(p) %"
    }
}

// MARK: - Modulation matrix

struct AUModMatrixView: View {
    @ObservedObject var engine: VitalAUViewModel
    @State private var addSource = "lfo_1"
    @State private var addDest = "filter_1_cutoff"
    @State private var filterText = ""
    @State private var scrollTarget: String? = nil

    private var sources: [String] {
        engine.modulationSources.isEmpty ? Self.fallbackSources : engine.modulationSources
    }

    private var destinations: [String] {
        engine.modulationDestinations.isEmpty ? Self.fallbackDestinations : engine.modulationDestinations
    }

    private var filteredConnections: [ModConnection] {
        let q = filterText.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !q.isEmpty else { return engine.modConnections }
        return engine.modConnections.filter {
            $0.source.lowercased().contains(q) || $0.destination.lowercased().contains(q)
        }
    }

    var body: some View {
        VStack(spacing: 0) {
            header
            columnLabels
            ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(spacing: 6) {
                    ForEach(filteredConnections, id: \.routeKey) { conn in
                        AUModMatrixRow(engine: engine, connection: conn)
                            .id(conn.routeKey)
                    }
                    if engine.modConnections.isEmpty {
                        Text("No modulation connections — add one below")
                            .font(.system(size: 12, weight: .medium))
                            .foregroundColor(VitalColors.labelText)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 28)
                    }
                }
                .padding(8)
            }
            .onChange(of: scrollTarget) { target in
                guard let target else { return }
                DispatchQueue.main.async {
                    withAnimation { proxy.scrollTo(target, anchor: .center) }
                    scrollTarget = nil
                }
            }
            }
            addBar
        }
        .background(
            RoundedRectangle(cornerRadius: 5)
                .fill(VitalColors.body)
                .overlay(RoundedRectangle(cornerRadius: 5).stroke(VitalColors.panelEdge, lineWidth: 1))
        )
        .onAppear {
            engine.refreshModulations()
            if sources.contains("lfo_1") { addSource = "lfo_1" }
            else if let s = sources.first { addSource = s }
            if destinations.contains("filter_1_cutoff") { addDest = "filter_1_cutoff" }
            else if let d = destinations.first { addDest = d }
        }
    }

    private var header: some View {
        HStack {
            Text("MODULATION MATRIX")
                .font(.system(size: 11, weight: .black))
                .foregroundColor(VitalColors.bodyText)
                .tracking(1)
            Spacer()
            Text("\(engine.modConnections.count) connections")
                .font(.system(size: 10, weight: .medium, design: .monospaced))
                .foregroundColor(VitalColors.labelText)
            TextField("Filter…", text: $filterText)
                .textFieldStyle(.plain)
                .font(.system(size: 11))
                .foregroundColor(VitalColors.bodyText)
                .padding(.horizontal, 8).padding(.vertical, 5)
                .frame(width: 140)
                .background(VitalColors.widgetBg)
                .cornerRadius(3)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(VitalColors.bodyHeading)
    }

    private var columnLabels: some View {
        HStack(spacing: 6) {
            Text("BYP").frame(width: 28)
            Text("SOURCE").frame(width: 120, alignment: .leading)
            Text("±").frame(width: 28)
            Text("ST").frame(width: 28)
            Text("MORPH").frame(width: 52)
            Text("AMOUNT").frame(maxWidth: .infinity)
            Text("DESTINATION").frame(maxWidth: .infinity, alignment: .leading)
            Text("").frame(width: 28)
        }
        .font(.system(size: 8, weight: .bold))
        .foregroundColor(VitalColors.labelText)
        .padding(.horizontal, 14)
        .padding(.vertical, 5)
        .background(VitalColors.headerBg)
    }

    private var addBar: some View {
        HStack(spacing: 8) {
            Picker("SRC", selection: $addSource) {
                ForEach(sources, id: \.self) { Text(Self.shortName($0)).tag($0) }
            }
            .pickerStyle(.menu)
            .frame(maxWidth: .infinity)

            Image(systemName: "arrow.right")
                .font(.system(size: 10, weight: .bold))
                .foregroundColor(VitalColors.labelText)

            Picker("DST", selection: $addDest) {
                ForEach(destinations, id: \.self) { Text(Self.shortName($0)).tag($0) }
            }
            .pickerStyle(.menu)
            .frame(maxWidth: .infinity)

            Button {
                filterText = ""   // a filter must not hide the new row
                engine.addModulation(source: addSource, destination: addDest, amount: 0.5)
                scrollTarget = addSource + ">" + addDest
            } label: {
                Text("ADD")
                    .font(.system(size: 11, weight: .bold))
                    .foregroundColor(.black)
                    .padding(.horizontal, 14).padding(.vertical, 8)
                    .background(VitalColors.modTeal)
                    .cornerRadius(4)
            }.buttonStyle(.plain)
        }
        .padding(10)
        .background(VitalColors.bodyHeading)
    }

    static func shortName(_ name: String) -> String {
        name.replacingOccurrences(of: "macro_control_", with: "macro_")
            .replacingOccurrences(of: "oscillator_", with: "osc_")
    }

    static let fallbackSources = [
        "env_1","env_2","env_3","env_4","env_5","env_6",
        "lfo_1","lfo_2","lfo_3","lfo_4","lfo_5","lfo_6","lfo_7","lfo_8",
        "random_1","random_2","random_3","random_4",
        "macro_control_1","macro_control_2","macro_control_3","macro_control_4",
        "note","velocity","mod_wheel","pitch_wheel","aftertouch","lift","note_in_octave","slide"
    ]

    static let fallbackDestinations = [
        "filter_1_cutoff","filter_1_resonance","filter_1_drive","filter_1_blend",
        "filter_2_cutoff","filter_2_resonance","filter_2_drive","filter_2_blend",
        "osc_1_level","osc_2_level","osc_3_level",
        "osc_1_pan","osc_2_pan","osc_3_pan",
        "osc_1_wave_frame","osc_2_wave_frame","osc_3_wave_frame",
        "osc_1_transpose","osc_2_transpose","osc_3_transpose",
        "osc_1_tune","osc_2_tune","osc_3_tune",
        "osc_1_unison_detune","osc_2_unison_detune","osc_3_unison_detune",
        "osc_1_phase","osc_2_phase","osc_3_phase",
        "osc_1_spectral_morph_amount","osc_2_spectral_morph_amount","osc_3_spectral_morph_amount",
        "osc_1_distortion_amount","osc_2_distortion_amount","osc_3_distortion_amount",
        "sample_level","sample_pan","sample_transpose",
        "volume","env_1_attack","env_1_decay","env_1_sustain","env_1_release",
        "lfo_1_frequency","lfo_2_frequency","macro_control_1","macro_control_2",
        "reverb_dry_wet","delay_dry_wet","chorus_dry_wet","flanger_dry_wet","phaser_dry_wet",
        "distortion_drive","filter_fx_cutoff","eq_low_gain","eq_band_gain","eq_high_gain"
    ]
}

// MARK: - Integer amount field (-100…+100, tap to type)

private struct AUModAmountField: View {
    /// Engine-side UI amount in -1…1.
    let amount: Float
    /// Called with the new amount already divided by 100.0 (-1…1).
    let onCommit: (Float) -> Void

    @State private var editing = false
    @State private var text = ""
    @FocusState private var focused: Bool

    private var intValue: Int { Int((amount * 100).rounded()) }

    private var displayText: String {
        intValue > 0 ? "+\(intValue)" : "\(intValue)"
    }

    var body: some View {
        Group {
            if editing {
                TextField("", text: $text)
                    .focused($focused)
                    .multilineTextAlignment(.center)
                    .textFieldStyle(.plain)
                    .font(.system(size: 10, weight: .bold, design: .monospaced))
                    .foregroundColor(VitalColors.modTeal)
                    .frame(width: 54, height: 16)
                    .background(VitalColors.bodyHeading)
                    .cornerRadius(3)
                    #if os(iOS)
                    .keyboardType(.numbersAndPunctuation)
                    #endif
                    .onSubmit { commit() }
                    .onChange(of: focused) { isFocused in
                        if !isFocused && editing { commit() }
                    }
            } else {
                Text(displayText)
                    .font(.system(size: 9, weight: .medium, design: .monospaced))
                    .foregroundColor(VitalColors.labelText)
                    .frame(width: 54, height: 16)
                    .contentShape(Rectangle())
                    .onTapGesture {
                        text = "\(intValue)"
                        editing = true
                        DispatchQueue.main.async { focused = true }
                    }
            }
        }
    }

    private func commit() {
        guard editing else { return }
        editing = false
        focused = false
        let cleaned = text
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: ",", with: ".")
        guard let typed = Float(cleaned) else { return }
        let clamped = min(100, max(-100, typed.rounded()))
        onCommit(clamped / 100.0)
    }
}

// MARK: - Connection row

private struct AUModMatrixRow: View {
    @ObservedObject var engine: VitalAUViewModel
    let connection: ModConnection

    private var live: ModConnection {
        engine.modConnections.first(where: {
            $0.source == connection.source && $0.destination == connection.destination
        }) ?? connection
    }

    var body: some View {
        HStack(spacing: 6) {
            // Bypass
            Button {
                engine.setModulationBypass(source: live.source, destination: live.destination, !live.bypass)
            } label: {
                Circle()
                    .fill(live.bypass ? VitalColors.powerOff : VitalColors.modTeal)
                    .frame(width: 10, height: 10)
                    .shadow(color: live.bypass ? .clear : VitalColors.modTeal.opacity(0.55), radius: 3)
            }
            .buttonStyle(.plain)
            .frame(width: 28)

            Text(AUModMatrixView.shortName(live.source))
                .font(.system(size: 10, weight: .semibold, design: .monospaced))
                .foregroundColor(VitalColors.modTeal)
                .frame(width: 120, alignment: .leading)
                .lineLimit(1).minimumScaleFactor(0.65)

            // Bipolar
            Button {
                engine.setModulationBipolar(source: live.source, destination: live.destination, !live.bipolar)
            } label: {
                Text("±")
                    .font(.system(size: 12, weight: .bold))
                    .foregroundColor(live.bipolar ? .black : VitalColors.labelText)
                    .frame(width: 26, height: 22)
                    .background(live.bipolar ? VitalColors.modTeal : VitalColors.bodyHeading)
                    .cornerRadius(3)
            }.buttonStyle(.plain)

            // Stereo
            Button {
                engine.setModulationStereo(source: live.source, destination: live.destination, !live.stereo)
            } label: {
                Text("ST")
                    .font(.system(size: 9, weight: .bold))
                    .foregroundColor(live.stereo ? .black : VitalColors.labelText)
                    .frame(width: 26, height: 22)
                    .background(live.stereo ? VitalColors.accent : VitalColors.bodyHeading)
                    .cornerRadius(3)
            }.buttonStyle(.plain)

            // Morph / power
            VitalKnob(label: "", value: Binding(
                get: { (live.power + 1) * 0.5 },
                set: { engine.setModulationPower(source: live.source, destination: live.destination, $0 * 2 - 1) }
            ), size: 28, color: VitalColors.warmOrange)
            .frame(width: 52)

            // Amount: Serum-style integer scale -100…+100 (engine gets value / 100)
            VStack(spacing: 2) {
                Slider(value: Binding(
                    get: { Double((live.amount * 100).rounded()) },
                    set: { engine.updateModulation(source: live.source, destination: live.destination,
                                                   amount: Float($0.rounded()) / 100.0) }
                ), in: -100...100, step: 1)
                .accentColor(VitalColors.modTeal)
                AUModAmountField(amount: live.amount) { newAmount in
                    engine.updateModulation(source: live.source, destination: live.destination, amount: newAmount)
                }
            }
            .frame(maxWidth: .infinity)

            Text(AUModMatrixView.shortName(live.destination))
                .font(.system(size: 10, weight: .semibold, design: .monospaced))
                .foregroundColor(VitalColors.accent)
                .frame(maxWidth: .infinity, alignment: .leading)
                .lineLimit(1).minimumScaleFactor(0.65)

            Button {
                engine.removeModulation(source: live.source, destination: live.destination)
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 10, weight: .bold))
                    .foregroundColor(VitalColors.labelText)
                    .frame(width: 26, height: 22)
                    .background(VitalColors.bodyHeading)
                    .cornerRadius(3)
            }.buttonStyle(.plain)
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 7)
        .background(
            RoundedRectangle(cornerRadius: 4)
                .fill(VitalColors.widgetBg)
                .overlay(RoundedRectangle(cornerRadius: 4).stroke(VitalColors.panelEdge, lineWidth: 1))
        )
        .opacity(live.bypass ? 0.45 : 1)
    }
}

// MARK: - Extra FX panel (tempo / frequency / distortion filter)

struct AUEffectsExtraPanel: View {
    @ObservedObject var engine: VitalAUViewModel

    var body: some View {
        sectionChrome {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(alignment: .top, spacing: 0) {
                    delayBlock
                    Divider().background(Color.white.opacity(0.08))
                    modulationFxBlock
                    Divider().background(Color.white.opacity(0.08))
                    compressorModeBlock
                    Divider().background(Color.white.opacity(0.08))
                    distortionFilterBlock
                }
            }
        }
    }

    private func header(_ text: String, color: Color) -> some View {
        Text(text)
            .font(.system(size: 9, weight: .bold)).tracking(1.0)
            .foregroundColor(color)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 8).padding(.vertical, 5)
            .background(VitalColors.bodyHeading)
    }

    private var delayBlock: some View {
        VStack(spacing: 0) {
            header("DELAY TEMPO", color: VitalColors.fxDelay)
            VStack(spacing: 6) {
                tempoStepper(label: "MAIN", names: VitalAUViewModel.tempoNames,
                             value: engine.delayTempo, color: VitalColors.fxDelay) {
                    engine.setDelayTempo($0)
                }
                tempoStepper(label: "AUX", names: VitalAUViewModel.tempoNames,
                             value: engine.delayAuxTempo, color: VitalColors.fxDelay) {
                    engine.setDelayAuxTempo($0)
                }
            }
            .padding(8)
        }
        .frame(width: 150)
    }

    private var modulationFxBlock: some View {
        VStack(spacing: 0) {
            header("FLANGER / PHASER", color: VitalColors.fxFlanger)
            HStack(spacing: 14) {
                VitalKnob(label: "FLG FREQ", value: Binding(
                    get: { engine.flangerFrequency }, set: { engine.setFlangerFrequency($0) }
                ), size: 34, color: VitalColors.fxFlanger, modDestination: "flanger_frequency")
                VitalKnob(label: "PHS FREQ", value: Binding(
                    get: { engine.phaserFrequency }, set: { engine.setPhaserFrequency($0) }
                ), size: 34, color: VitalColors.fxPhaser, modDestination: "phaser_frequency")
            }
            .padding(8)
        }
        .frame(width: 140)
    }

    private var compressorModeBlock: some View {
        VStack(spacing: 0) {
            header("COMPRESSOR MODE", color: VitalColors.fxCompressor)
            VStack(spacing: 4) {
                compressorModeButton("SINGLE", selected: engine.compressorBands == 3) {
                    engine.setCompressorMode(multibandOTT: false)
                }
                compressorModeButton("MULTIBAND (OTT)", selected: engine.compressorBands == 0) {
                    engine.setCompressorMode(multibandOTT: true)
                }
            }
            .padding(8)
        }
        .frame(width: 130)
    }

    private func compressorModeButton(_ title: String, selected: Bool,
                                      action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.system(size: 8, weight: .bold))
                .foregroundColor(selected ? .black : VitalColors.labelText)
                .frame(maxWidth: .infinity)
                .frame(height: 22)
                .background(selected ? VitalColors.fxCompressor : VitalColors.bodyHeading)
                .cornerRadius(2)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private var distortionFilterBlock: some View {
        VStack(spacing: 0) {
            header("DISTORTION FILTER", color: VitalColors.fxDistortion)
            HStack(spacing: 12) {
                VStack(spacing: 2) {
                    ForEach(Array(VitalAUViewModel.distortionFilterOrderNames.enumerated()), id: \.offset) { idx, name in
                        Button { engine.setDistortionFilterOrder(idx) } label: {
                            Text(name)
                                .font(.system(size: 8, weight: .bold))
                                .foregroundColor(engine.distortionFilterOrder == idx ? .black : VitalColors.labelText)
                                .frame(width: 38, height: 18)
                                .background(engine.distortionFilterOrder == idx ? VitalColors.fxDistortion : VitalColors.bodyHeading)
                                .cornerRadius(2)
                        }.buttonStyle(.plain)
                    }
                }
                VitalKnob(label: "CUTOFF", value: Binding(
                    get: { engine.distortionFilterCutoff }, set: { engine.setDistortionFilterCutoff($0) }
                ), size: 34, color: VitalColors.fxDistortion, modDestination: "distortion_filter_cutoff")
                VitalKnob(label: "RES", value: Binding(
                    get: { engine.distortionFilterResonance }, set: { engine.setDistortionFilterResonance($0) }
                ), size: 34, color: VitalColors.fxDistortion, modDestination: "distortion_filter_resonance")
                VitalKnob(label: "BLEND", value: Binding(
                    get: { engine.distortionFilterBlend }, set: { engine.setDistortionFilterBlend($0) }
                ), size: 34, color: VitalColors.fxDistortion, modDestination: "distortion_filter_blend")
            }
            .padding(8)
            .opacity(engine.distortionFilterOrder == 0 ? 0.55 : 1)
        }
        .frame(width: 260)
    }
}

// MARK: - Preset Model

// MARK: - Imported Preset (mirrors VitalbankImporter in standalone target)

struct ImportedPreset: Identifiable, Codable, Equatable {
    let id: UUID
    let name: String
    let bankName: String
    let relativePath: String   // relative to importedPresetsDirectory

    init(name: String, bankName: String, relativePath: String) {
        self.id = UUID()
        self.name = name
        self.bankName = bankName
        self.relativePath = relativePath
    }

    var url: URL {
        AUVitalbankImporter.importedPresetsDirectory.appendingPathComponent(relativePath)
    }
}

enum AUVitalbankImporter {

    static var importedPresetsDirectory: URL {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let dir  = docs.appendingPathComponent("ImportedPresets", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    static func importBank(from bankURL: URL) throws -> [ImportedPreset] {
        let bankName = bankURL.deletingPathExtension().lastPathComponent
        let bankDir  = importedPresetsDirectory.appendingPathComponent(bankName, isDirectory: true)
        let tmpDir   = FileManager.default.temporaryDirectory
            .appendingPathComponent(UUID().uuidString, isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tmpDir) }

        let extracted = try ZipExtractor.extractZip(bankURL, toDirectory: tmpDir, fileExtension: "vital")
        guard !extracted.isEmpty else {
            throw NSError(domain: "AUVitalbankImporter", code: -2,
                          userInfo: [NSLocalizedDescriptionKey: "No .vital presets found in this bank"])
        }
        try FileManager.default.createDirectory(at: bankDir, withIntermediateDirectories: true)
        var imported: [ImportedPreset] = []
        for srcURL in extracted {
            let destURL = bankDir.appendingPathComponent(srcURL.lastPathComponent)
            try? FileManager.default.removeItem(at: destURL)
            try FileManager.default.copyItem(at: srcURL, to: destURL)
            imported.append(ImportedPreset(
                name: srcURL.deletingPathExtension().lastPathComponent,
                bankName: bankName,
                relativePath: "\(bankName)/\(srcURL.lastPathComponent)"))
        }
        return imported.sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
    }

    static func importFolder(from folderURL: URL) throws -> [ImportedPreset] {
        let fm         = FileManager.default
        let folderName = folderURL.lastPathComponent
        var results:          [ImportedPreset] = []
        var processedPackDirs = Set<String>()
        guard let enumerator = fm.enumerator(at: folderURL,
                                              includingPropertiesForKeys: [.isDirectoryKey],
                                              options: .skipsHiddenFiles) else {
            throw NSError(domain: "AUVitalbankImporter", code: -3,
                          userInfo: [NSLocalizedDescriptionKey: "Could not read folder"])
        }
        for case let item as URL in enumerator {
            guard item.pathExtension.lowercased() == "vital" else { continue }
            let parentDir  = item.deletingLastPathComponent()
            let parentName = parentDir.lastPathComponent
            let bankName: String
            let packDir:  URL
            if parentName.localizedCaseInsensitiveCompare("Presets") == .orderedSame {
                let gp = parentDir.deletingLastPathComponent()
                bankName = gp.lastPathComponent == folderName ? folderName : gp.lastPathComponent
                packDir  = gp
            } else {
                bankName = parentName == folderName ? folderName : parentName
                packDir  = parentDir
            }
            if !processedPackDirs.contains(packDir.path) {
                processedPackDirs.insert(packDir.path)
                copyAuxFolders(from: packDir, toBankNamed: bankName, fm: fm)
            }
            let bankDir = importedPresetsDirectory.appendingPathComponent(bankName, isDirectory: true)
            try fm.createDirectory(at: bankDir, withIntermediateDirectories: true)
            let dest = bankDir.appendingPathComponent(item.lastPathComponent)
            try? fm.removeItem(at: dest)
            try fm.copyItem(at: item, to: dest)
            results.append(ImportedPreset(
                name: item.deletingPathExtension().lastPathComponent,
                bankName: bankName,
                relativePath: "\(bankName)/\(item.lastPathComponent)"))
        }
        guard !results.isEmpty else {
            throw NSError(domain: "AUVitalbankImporter", code: -4,
                          userInfo: [NSLocalizedDescriptionKey: "No .vital presets found in folder"])
        }
        return results.sorted {
            $0.bankName == $1.bankName
                ? $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending
                : $0.bankName.localizedCaseInsensitiveCompare($1.bankName) == .orderedAscending
        }
    }

    private static func copyAuxFolders(from packDir: URL, toBankNamed bankName: String,
                                       fm: FileManager) {
        for subfolder in ["Wavetables", "Samples"] {
            let src = packDir.appendingPathComponent(subfolder)
            var isDir: ObjCBool = false
            guard fm.fileExists(atPath: src.path, isDirectory: &isDir), isDir.boolValue else { continue }
            let dest = importedPresetsDirectory
                .appendingPathComponent(bankName)
                .appendingPathComponent(subfolder)
            try? fm.createDirectory(at: dest, withIntermediateDirectories: true)
            let items = (try? fm.contentsOfDirectory(at: src,
                                                     includingPropertiesForKeys: nil,
                                                     options: .skipsHiddenFiles)) ?? []
            for file in items {
                let fileDest = dest.appendingPathComponent(file.lastPathComponent)
                try? fm.removeItem(at: fileDest)
                try? fm.copyItem(at: file, to: fileDest)
            }
        }
    }
}

// MARK: - Navigation entry (custom preset or imported .vital)

enum AUNavEntry {
    case custom(VitalPreset)
    case imported(ImportedPreset)
    var name: String {
        switch self {
        case .custom(let p):   return p.name
        case .imported(let p): return p.name
        }
    }
}

// MARK: -

struct VitalPreset: Codable, Identifiable {
    var id: UUID = UUID()
    var name: String
    var category: String = "Custom"

    // Oscillators
    var osc1On: Bool = true;     var osc1Level: Float = 1.0;   var osc1Pan: Float = 0.5
    var osc1Transpose: Float = 0; var osc1WaveForm: Int = 0

    var osc2On: Bool = false;    var osc2Level: Float = 0.0;   var osc2Pan: Float = 0.5
    var osc2Transpose: Float = 0; var osc2WaveForm: Int = 0

    var osc3On: Bool = false;    var osc3Level: Float = 0.0;   var osc3Pan: Float = 0.5
    var osc3Transpose: Float = 0; var osc3WaveForm: Int = 0

    // Filter 1
    var filterCutoff: Float = 100; var filterResonance: Float = 0.5
    var filterDrive: Float = 0;    var filterModel: Int = 0

    // Filter 2
    var filter2On: Bool = false
    var filter2Cutoff: Float = 100; var filter2Resonance: Float = 0.5
    var filter2Drive: Float = 0;    var filter2Model: Int = 0

    // OSC → filter routing (0=F1, 1=F2, 2=Both)
    var osc1FilterRoute: Int = 0
    var osc2FilterRoute: Int = 0
    var osc3FilterRoute: Int = 0

    // Envelopes
    var env1Attack: Float = 0.003; var env1Decay: Float = 0.25
    var env1Sustain: Float = 0.70; var env1Release: Float = 0.40

    var env2Attack: Float = 0.003; var env2Decay: Float = 0.40
    var env2Sustain: Float = 0.0;  var env2Release: Float = 0.30

    // LFO
    var lfo1Rate: Float = 0.25
    var lfo1Amount: Float = 0.0
    var lfo1Target: Int = 0

    // FX
    var reverbMix: Float = 0.0;  var delayMix: Float = 0.0
    var chorusMix: Float = 0.0;  var distortionMix: Float = 0.0

    // Voice
    var legato: Bool  = false
    var glide:  Float = 0.0

    // Master
    var masterVolume: Float = 0.8601
}

// MARK: - Preset Styles

enum PresetStyle: String, CaseIterable, Identifiable {
    case pad = "Pad"
    case lead = "Lead"
    case bass = "Bass"
    case pluck = "Pluck"
    case keys = "Keys"
    case ambient = "Ambient"
    case arp = "Arp"
    case brass = "Brass"

    var id: String { rawValue }

    var emoji: String {
        switch self {
        case .pad:     return "🌊"
        case .lead:    return "🎵"
        case .bass:    return "🔊"
        case .pluck:   return "✨"
        case .keys:    return "🎹"
        case .ambient: return "🌌"
        case .arp:     return "⚡️"
        case .brass:   return "🎺"
        }
    }
}

// MARK: - Preset Manager

@MainActor
final class PresetManager: ObservableObject {
    @Published var presets: [VitalPreset] = []
    @Published var importedPresets: [ImportedPreset] = []

    private let storageURL: URL = {
        FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("vitalsynth_presets.json")
    }()

    private let importedStorageURL: URL = {
        FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("vitalsynth_imported_index.json")
    }()

    init() { loadFromDisk(); loadImportedFromDisk() }

    func save(_ preset: VitalPreset) {
        if let idx = presets.firstIndex(where: { $0.id == preset.id }) {
            presets[idx] = preset
        } else {
            presets.insert(preset, at: 0)
        }
        persist()
    }

    func delete(at offsets: IndexSet) {
        presets.remove(atOffsets: offsets)
        persist()
    }

    func delete(_ preset: VitalPreset) {
        presets.removeAll { $0.id == preset.id }
        persist()
    }

    func exportData() -> Data? {
        try? JSONEncoder().encode(presets)
    }

    func importData(_ data: Data) {
        guard let decoded = try? JSONDecoder().decode([VitalPreset].self, from: data) else { return }
        for preset in decoded where !presets.contains(where: { $0.id == preset.id }) {
            presets.append(preset)
        }
        persist()
    }

    // MARK: Imported bank/folder presets

    var importedBankNames: [String] {
        var seen = Set<String>()
        var names: [String] = []
        for p in importedPresets where seen.insert(p.bankName).inserted { names.append(p.bankName) }
        return names
    }

    func loadImportedFromDisk() {
        guard let data = try? Data(contentsOf: importedStorageURL),
              let decoded = try? JSONDecoder().decode([ImportedPreset].self, from: data)
        else { return }
        importedPresets = decoded.filter { FileManager.default.fileExists(atPath: $0.url.path) }
    }

    func persistImported() {
        if let data = try? JSONEncoder().encode(importedPresets) {
            try? data.write(to: importedStorageURL, options: .atomic)
        }
    }

    func importBank(from bankURL: URL) async throws -> Int {
        let newPresets = try await Task.detached(priority: .userInitiated) {
            try AUVitalbankImporter.importBank(from: bankURL)
        }.value
        let existing = Set(importedPresets.map(\.relativePath))
        let toAdd = newPresets.filter { !existing.contains($0.relativePath) }
        importedPresets.append(contentsOf: toAdd)
        persistImported()
        return toAdd.count
    }

    func importFolder(from folderURL: URL) async throws -> Int {
        let newPresets = try await Task.detached(priority: .userInitiated) {
            try AUVitalbankImporter.importFolder(from: folderURL)
        }.value
        let existing = Set(importedPresets.map(\.relativePath))
        let toAdd = newPresets.filter { !existing.contains($0.relativePath) }
        importedPresets.append(contentsOf: toAdd)
        persistImported()
        return toAdd.count
    }

    func deleteImported(_ preset: ImportedPreset) {
        importedPresets.removeAll { $0.id == preset.id }
        persistImported()
    }

    func randomPreset(style: PresetStyle) -> VitalPreset {
        var p = VitalPreset(name: randomName(), category: style.rawValue)
        configure(&p, style: style)
        return p
    }

    private func persist() {
        if let data = try? JSONEncoder().encode(presets) {
            try? data.write(to: storageURL, options: .atomic)
        }
    }

    private func loadFromDisk() {
        guard let data = try? Data(contentsOf: storageURL),
              let decoded = try? JSONDecoder().decode([VitalPreset].self, from: data)
        else { return }
        presets = decoded
    }

    private static let adjectives = [
        "Dark", "Bright", "Warm", "Cold", "Deep", "Shimmer", "Lush", "Raw",
        "Hollow", "Silky", "Punchy", "Dreamy", "Rich", "Airy", "Stark",
        "Glassy", "Velvety", "Hazy", "Crisp", "Distant"
    ]
    private static let nouns = [
        "Horizon", "Cascade", "Dusk", "Nova", "Vapor", "Drift", "Pulse",
        "Aurora", "Shadow", "Crystal", "Mist", "Storm", "Tide", "Echo",
        "Bloom", "Veil", "Ember", "Wave", "Current", "Prism"
    ]

    private func randomName() -> String {
        (Self.adjectives.randomElement() ?? "Deep") + " " + (Self.nouns.randomElement() ?? "Echo")
    }

    private func rnd(_ lo: Float, _ hi: Float) -> Float { Float.random(in: lo...hi) }
    private func pick<T>(_ items: [T]) -> T { items.randomElement()! }

    private func configure(_ p: inout VitalPreset, style: PresetStyle) {
        p.osc1On    = true
        p.osc1Level = rnd(0.7, 1.0)
        p.osc1Pan   = rnd(0.42, 0.58)
        p.masterVolume = 0.8601

        // New field defaults (overridden per style below)
        p.filter2On = false
        p.filter2Cutoff = 100; p.filter2Resonance = 0.5; p.filter2Drive = 0; p.filter2Model = 0
        p.osc1FilterRoute = 0; p.osc2FilterRoute = 0; p.osc3FilterRoute = 0
        p.lfo1Amount = 0.0; p.lfo1Target = 0

        switch style {
        case .pad:
            p.osc1WaveForm    = pick([0, 1, 2])
            p.osc2On          = true
            p.osc2Level       = rnd(0.4, 0.8)
            p.osc2Pan         = 1.0 - p.osc1Pan
            p.osc2Transpose   = rnd(-7, 7)
            p.osc2WaveForm    = pick([1, 2])
            p.filterCutoff    = rnd(80, 120)
            p.filterResonance = rnd(0.1, 0.35)
            p.env1Attack      = rnd(0.25, 0.80)
            p.env1Decay       = rnd(0.20, 0.60)
            p.env1Sustain     = rnd(0.55, 0.90)
            p.env1Release     = rnd(0.50, 1.0)
            p.reverbMix       = rnd(0.30, 0.65)
            p.chorusMix       = rnd(0.10, 0.40)
            p.filter2On       = Bool.random()
            if p.filter2On {
                p.osc2FilterRoute  = 1
                p.filter2Cutoff    = rnd(70, 110)
                p.filter2Resonance = rnd(0.0, 0.3)
            }
            p.lfo1Rate = rnd(0.05, 0.20); p.lfo1Target = 0; p.lfo1Amount = rnd(0.10, 0.30)
        case .lead:
            p.osc1WaveForm    = pick([0, 3])
            p.osc2On          = Bool.random()
            p.osc2Level       = rnd(0.0, 0.30)
            p.osc2Transpose   = Float(pick([0, 7, 12]))
            p.filterCutoff    = rnd(70, 110)
            p.filterResonance = rnd(0.25, 0.55)
            p.filterDrive     = rnd(0.0, 0.3)
            p.env1Attack      = rnd(0.001, 0.03)
            p.env1Decay       = rnd(0.10, 0.40)
            p.env1Sustain     = rnd(0.35, 0.75)
            p.env1Release     = rnd(0.10, 0.40)
            p.distortionMix   = rnd(0.0, 0.2)
            p.lfo1Rate = rnd(0.15, 0.50); p.lfo1Target = 0; p.lfo1Amount = rnd(0.10, 0.35)
        case .bass:
            p.osc1WaveForm    = pick([0, 3])
            p.osc1Transpose   = Float(pick([-24, -12, -12]))
            p.osc2On          = Bool.random()
            p.osc2Level       = rnd(0.0, 0.5)
            p.osc2Transpose   = p.osc1Transpose + Float(pick([0, 12]))
            p.osc2WaveForm    = pick([0, 3])
            p.filterCutoff    = rnd(30, 75)
            p.filterResonance = rnd(0.25, 0.65)
            p.filterDrive     = rnd(0.0, 0.4)
            p.env1Attack      = rnd(0.001, 0.01)
            p.env1Decay       = rnd(0.10, 0.35)
            p.env1Sustain     = rnd(0.0, 0.40)
            p.env1Release     = rnd(0.05, 0.25)
            p.distortionMix   = rnd(0.0, 0.35)
            p.filter2On = Bool.random()
            if p.filter2On && p.osc2On {
                p.osc2FilterRoute  = 1
                p.filter2Cutoff    = rnd(60, 90)
                p.filter2Resonance = rnd(0.1, 0.4)
            }
            p.lfo1Rate = rnd(0.25, 1.0); p.lfo1Target = 4; p.lfo1Amount = rnd(0.0, 0.15)
        case .pluck:
            p.osc1WaveForm    = pick([0, 1, 2])
            p.filterCutoff    = rnd(60, 100)
            p.filterResonance = rnd(0.1, 0.4)
            p.env1Attack      = 0.001
            p.env1Decay       = rnd(0.08, 0.35)
            p.env1Sustain     = 0.0
            p.env1Release     = rnd(0.05, 0.25)
            p.reverbMix       = rnd(0.0, 0.3)
            p.delayMix        = rnd(0.0, 0.25)
            p.lfo1Rate = rnd(0.10, 0.30); p.lfo1Target = 0; p.lfo1Amount = rnd(0.0, 0.10)
        case .keys:
            p.osc1WaveForm    = pick([0, 1, 2, 3])
            p.osc2On          = Bool.random()
            p.osc2Level       = rnd(0.0, 0.4)
            p.osc2Transpose   = Float(pick([0, 12]))
            p.filterCutoff    = rnd(80, 115)
            p.filterResonance = rnd(0.1, 0.4)
            p.env1Attack      = rnd(0.001, 0.05)
            p.env1Decay       = rnd(0.20, 0.80)
            p.env1Sustain     = rnd(0.40, 0.70)
            p.env1Release     = rnd(0.30, 0.80)
            p.reverbMix       = rnd(0.0, 0.25)
            p.filter2On = Bool.random()
            if p.filter2On {
                p.filter2Cutoff    = rnd(85, 120)
                p.filter2Resonance = rnd(0.0, 0.25)
            }
            p.lfo1Rate = rnd(0.10, 0.30); p.lfo1Target = 0; p.lfo1Amount = rnd(0.0, 0.20)
        case .ambient:
            p.osc1WaveForm    = pick([1, 2])
            p.osc2On          = true
            p.osc2Level       = rnd(0.5, 0.9)
            p.osc2Pan         = 1.0 - p.osc1Pan
            p.osc2Transpose   = rnd(-5, 5)
            p.osc2WaveForm    = pick([1, 2])
            p.osc3On          = Bool.random()
            p.osc3Level       = rnd(0.2, 0.6)
            p.osc3Transpose   = rnd(-7, 7)
            p.filterCutoff    = rnd(85, 125)
            p.filterResonance = rnd(0.0, 0.25)
            p.env1Attack      = rnd(0.50, 1.0)
            p.env1Decay       = rnd(0.40, 0.90)
            p.env1Sustain     = rnd(0.65, 1.0)
            p.env1Release     = rnd(0.60, 1.0)
            p.reverbMix       = rnd(0.50, 0.85)
            p.chorusMix       = rnd(0.20, 0.55)
            p.delayMix        = rnd(0.0, 0.35)
            p.filter2On       = true
            p.osc1FilterRoute = 0; p.osc2FilterRoute = 1
            p.osc3FilterRoute = p.osc3On ? 2 : 0
            p.filter2Cutoff   = rnd(80, 120); p.filter2Resonance = rnd(0.0, 0.20)
            p.lfo1Rate = rnd(0.03, 0.12); p.lfo1Target = pick([0, 1]); p.lfo1Amount = rnd(0.20, 0.50)
        case .arp:
            p.osc1WaveForm    = pick([0, 3])
            p.osc2On          = Bool.random()
            p.osc2Level       = rnd(0.0, 0.5)
            p.osc2Transpose   = Float(pick([7, 12, 24]))
            p.filterCutoff    = rnd(60, 100)
            p.filterResonance = rnd(0.30, 0.65)
            p.env1Attack      = 0.001
            p.env1Decay       = rnd(0.05, 0.20)
            p.env1Sustain     = rnd(0.0, 0.40)
            p.env1Release     = rnd(0.05, 0.20)
            p.delayMix        = rnd(0.20, 0.55)
            p.lfo1Rate = rnd(0.25, 0.80); p.lfo1Target = 0; p.lfo1Amount = rnd(0.25, 0.50)
        case .brass:
            p.osc1WaveForm    = 0
            p.osc2On          = true
            p.osc2Level       = rnd(0.4, 0.8)
            p.osc2Transpose   = rnd(-2, 2)
            p.osc2WaveForm    = 0
            p.filterCutoff    = rnd(85, 118)
            p.filterResonance = rnd(0.20, 0.50)
            p.filterDrive     = rnd(0.1, 0.5)
            p.env1Attack      = rnd(0.03, 0.15)
            p.env1Decay       = rnd(0.10, 0.35)
            p.env1Sustain     = rnd(0.60, 0.85)
            p.env1Release     = rnd(0.10, 0.40)
            p.distortionMix   = rnd(0.0, 0.25)
            p.lfo1Rate = rnd(0.30, 0.70); p.lfo1Target = 4; p.lfo1Amount = rnd(0.0, 0.15)
        }
    }
}

// MARK: - FileDocument for preset export

struct PresetExportDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }
    let data: Data
    init(_ data: Data = Data()) { self.data = data }
    init(configuration: ReadConfiguration) throws {
        data = configuration.file.regularFileContents ?? Data()
    }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: data)
    }
}

// MARK: - Save Preset Sheet (iOS 14-compatible TextField dialog)

struct SavePresetSheet: View {
    @Binding var name: String
    @Binding var category: String
    let onSave: (String, String) -> Void
    @Environment(\.presentationMode) private var presentationMode

    private let categories = PresetStyle.allCases.map(\.rawValue) + ["Custom"]

    var body: some View {
        NavigationView {
            Form {
                Section(header: Text("Preset Name")) {
                    TextField("Name", text: $name)
                }
                Section(header: Text("Category")) {
                    Picker("Category", selection: $category) {
                        ForEach(categories, id: \.self) { cat in
                            let emoji = PresetStyle(rawValue: cat)?.emoji ?? "🎵"
                            Text("\(emoji)  \(cat)").tag(cat)
                        }
                    }
                    .pickerStyle(.inline)
                    .labelsHidden()
                }
            }
            .navigationTitle("Save Preset")
            .navigationBarTitleDisplayMode(.inline)
            .navigationBarItems(
                leading: Button("Cancel") {
                    presentationMode.wrappedValue.dismiss()
                }.foregroundColor(VitalColors.labelText),
                trailing: Button("Save") {
                    onSave(name, category)
                    presentationMode.wrappedValue.dismiss()
                }.foregroundColor(VitalColors.accent)
            )
        }
        .navigationViewStyle(.stack)
        .preferredColorScheme(.dark)
    }
}

// MARK: - Preset Sheet (works with VitalAUViewModel)

struct PresetSheet: View {
    @ObservedObject var manager: PresetManager
    @ObservedObject var viewModel: VitalAUViewModel
    @Environment(\.presentationMode) private var presentationMode

    @State private var selectedTab    = 0
    @State private var selectedStyle: PresetStyle = .pad
    @State private var saveNameText   = ""
    @State private var saveCategory   = "Custom"
    @State private var showSaveSheet  = false
    @State private var showImport     = false
    @State private var showExport     = false
    @State private var exportDoc      = PresetExportDocument()
    @State private var previewNotes: Set<Int> = []
    @State private var bankImportResult: String? = nil

    private let previewChord = [60, 64, 67]

    private var totalPresetCount: Int {
        manager.presets.count + manager.importedPresets.count
    }

    var body: some View {
        NavigationView {
            VStack(spacing: 0) {
                Picker("", selection: $selectedTab) {
                    Text("RANDOM").tag(0)
                    Text(totalPresetCount > 0 ? "SAVED (\(totalPresetCount))" : "SAVED").tag(1)
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, 16).padding(.vertical, 12)
                .background(VitalColors.headerBg)

                if selectedTab == 0 {
                    randomTab
                } else {
                    savedTab
                }

                // ── Preview keyboard ─────────────────────────────────────────
                previewKeyboardStrip
            }
            .background(VitalColors.background.ignoresSafeArea())
            .navigationTitle(totalPresetCount > 0 ? "Presets (\(totalPresetCount))" : "Presets")
            .navigationBarTitleDisplayMode(.inline)
            .navigationBarItems(trailing:
                Button("Done") { presentationMode.wrappedValue.dismiss() }
                    .foregroundColor(VitalColors.accent)
            )
            .sheet(isPresented: $showSaveSheet) {
                SavePresetSheet(name: $saveNameText, category: $saveCategory) { name, cat in
                    var preset = viewModel.capturePreset(name: name.isEmpty ? viewModel.currentPatch : name)
                    preset.category = cat
                    manager.save(preset)
                }
            }
            .fileExporter(isPresented: $showExport, document: exportDoc,
                          contentType: .json, defaultFilename: "vital_presets") { _ in }
            .fileImporter(
                isPresented: $showImport,
                allowedContentTypes: [
                    .json,
                    UTType(filenameExtension: "vital",     conformingTo: .data) ?? .data,
                    UTType(filenameExtension: "vitalbank", conformingTo: .data) ?? .data,
                    .folder
                ],
                onCompletion: handleImport
            )
            .alert(isPresented: Binding(
                get: { bankImportResult != nil },
                set: { if !$0 { bankImportResult = nil } }
            )) {
                Alert(title: Text("Import Result"),
                      message: Text(bankImportResult ?? ""),
                      dismissButton: .default(Text("OK")) { bankImportResult = nil })
            }
        }
        .navigationViewStyle(.stack)
        .preferredColorScheme(.dark)
    }

    private var randomTab: some View {
        ScrollView {
            VStack(spacing: 20) {
                LazyVGrid(
                    columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 4),
                    spacing: 8
                ) {
                    ForEach(PresetStyle.allCases) { style in
                        Button { selectedStyle = style } label: {
                            VStack(spacing: 5) {
                                Text(style.emoji).font(.system(size: 24))
                                Text(style.rawValue)
                                    .font(.system(size: 10, weight: .bold))
                                    .foregroundColor(selectedStyle == style
                                        ? .black : VitalColors.labelText)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 14)
                            .background(selectedStyle == style
                                ? VitalColors.accent : VitalColors.body)
                            .cornerRadius(10)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal)

                Button {
                    viewModel.allNotesOff()
                    previewNotes.removeAll()
                    let preset = manager.randomPreset(style: selectedStyle)
                    viewModel.applyPreset(preset)
                    playPreviewChord()
                } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "dice.fill")
                        Text("RANDOMIZE")
                            .font(.system(size: 14, weight: .black)).tracking(1.5)
                    }
                    .foregroundColor(.black)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 18)
                    .background(VitalColors.accent)
                    .cornerRadius(12)
                }
                .padding(.horizontal)
                .buttonStyle(.plain)

                Button {
                    saveNameText = viewModel.currentPatch
                    saveCategory = "Custom"
                    showSaveSheet = true
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "square.and.arrow.down")
                        Text("Save Current Patch")
                            .font(.system(size: 12, weight: .semibold))
                    }
                    .foregroundColor(VitalColors.accent)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 14)
                    .background(VitalColors.body)
                    .cornerRadius(10)
                    .overlay(RoundedRectangle(cornerRadius: 10)
                        .stroke(VitalColors.accent.opacity(0.35), lineWidth: 1))
                }
                .padding(.horizontal)
                .buttonStyle(.plain)
            }
            .padding(.vertical, 16)
        }
    }

    private var savedTab: some View {
        VStack(spacing: 0) {
            HStack(spacing: 12) {
                Button {
                    saveNameText = viewModel.currentPatch
                    saveCategory = "Custom"
                    showSaveSheet = true
                } label: {
                    Label("Save", systemImage: "square.and.arrow.down")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundColor(VitalColors.accent)
                }
                .buttonStyle(.plain)

                Spacer()

                Button {
                    if let data = manager.exportData() {
                        exportDoc = PresetExportDocument(data)
                        showExport = true
                    }
                } label: {
                    Label("Export", systemImage: "square.and.arrow.up")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundColor(VitalColors.accent)
                }
                .buttonStyle(.plain)
                .disabled(manager.presets.isEmpty)

                Button { showImport = true } label: {
                    Label("Import", systemImage: "square.and.arrow.down.on.square")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundColor(VitalColors.accent)
                }
                .buttonStyle(.plain)

                Button { showImport = true } label: {
                    Label("Bank", systemImage: "archivebox.fill")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundColor(VitalColors.modTeal)
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 16).padding(.vertical, 10)
            .background(VitalColors.bodyHeading)

            if manager.presets.isEmpty && manager.importedPresets.isEmpty {
                Spacer()
                VStack(spacing: 14) {
                    Image(systemName: "music.note.list")
                        .font(.system(size: 44))
                        .foregroundColor(VitalColors.labelText.opacity(0.5))
                    Text("No saved presets yet.\nRandomize something and save it,\nor import a .vitalbank file.")
                        .multilineTextAlignment(.center)
                        .font(.system(size: 13))
                        .foregroundColor(VitalColors.labelText)
                }
                Spacer()
            } else {
                List {
                    ForEach(orderedCategories, id: \.self) { cat in
                        let inCat = manager.presets.filter { $0.category == cat }
                        if !inCat.isEmpty {
                            Section(header: categoryHeader(cat)) {
                                ForEach(inCat) { preset in
                                    presetRow(preset)
                                        .listRowBackground(VitalColors.body)
                                        .listRowInsets(EdgeInsets(top: 0, leading: 0, bottom: 0, trailing: 0))
                                        .contextMenu {
                                            Button(action: { manager.delete(preset) }) {
                                                Label("Delete", systemImage: "trash")
                                            }
                                        }
                                }
                            }
                        }
                    }
                    ForEach(manager.importedBankNames, id: \.self) { bankName in
                        let inBank = manager.importedPresets.filter { $0.bankName == bankName }
                        if !inBank.isEmpty {
                            Section(header: importedBankHeader(bankName)) {
                                ForEach(inBank) { preset in
                                    importedPresetRow(preset)
                                        .listRowBackground(VitalColors.body)
                                        .listRowInsets(EdgeInsets(top: 0, leading: 0, bottom: 0, trailing: 0))
                                        .contextMenu {
                                            Button(action: { manager.deleteImported(preset) }) {
                                                Label("Delete", systemImage: "trash")
                                            }
                                        }
                                }
                            }
                        }
                    }
                }
                .listStyle(.plain)
                .background(VitalColors.background)
            }
        }
    }

    // MARK: - Category helpers

    private var orderedCategories: [String] {
        let defined = PresetStyle.allCases.map(\.rawValue) + ["Custom"]
        var seen = Set(defined)
        var extras: [String] = []
        for p in manager.presets where !seen.contains(p.category) {
            seen.insert(p.category); extras.append(p.category)
        }
        return defined + extras
    }

    private func categoryHeader(_ cat: String) -> some View {
        let emoji = PresetStyle(rawValue: cat)?.emoji ?? "🎵"
        let count = manager.presets.filter { $0.category == cat }.count
        return HStack(spacing: 6) {
            Text(emoji)
            Text(cat.uppercased())
                .font(.system(size: 10, weight: .bold)).tracking(1.2)
                .foregroundColor(VitalColors.labelText)
            Spacer()
            Text("\(count)")
                .font(.system(size: 10, weight: .semibold))
                .foregroundColor(VitalColors.labelText.opacity(0.7))
        }
        .textCase(nil)
    }

    private func importedBankHeader(_ name: String) -> some View {
        let count = manager.importedPresets.filter { $0.bankName == name }.count
        return HStack(spacing: 6) {
            Image(systemName: "archivebox.fill")
                .font(.system(size: 9))
                .foregroundColor(VitalColors.modTeal)
            Text(name.uppercased())
                .font(.system(size: 10, weight: .bold)).tracking(1.2)
                .foregroundColor(VitalColors.labelText)
            Spacer()
            Text("\(count)")
                .font(.system(size: 10, weight: .semibold))
                .foregroundColor(VitalColors.modTeal.opacity(0.8))
        }
        .textCase(nil)
    }

    private func importedPresetRow(_ preset: ImportedPreset) -> some View {
        Button {
            viewModel.allNotesOff()
            previewNotes.removeAll()
            viewModel.loadVitalPreset(from: preset.url)
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) { playPreviewChord() }
        } label: {
            HStack(spacing: 12) {
                Image(systemName: "waveform")
                    .font(.system(size: 16))
                    .foregroundColor(VitalColors.modTeal)
                    .frame(width: 36)
                VStack(alignment: .leading, spacing: 3) {
                    Text(preset.name)
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundColor(VitalColors.bodyText)
                    Text(preset.bankName)
                        .font(.system(size: 10))
                        .foregroundColor(VitalColors.labelText)
                }
                Spacer()
                Image(systemName: "play.circle")
                    .font(.system(size: 16))
                    .foregroundColor(VitalColors.modTeal.opacity(0.6))
            }
            .padding(.horizontal, 16).padding(.vertical, 12)
        }
        .buttonStyle(.plain)
    }

    // Tap to preview — no dismiss. Use "Done" to close.
    private func presetRow(_ preset: VitalPreset) -> some View {
        Button {
            viewModel.allNotesOff()
            previewNotes.removeAll()
            viewModel.applyPreset(preset)
            playPreviewChord()
        } label: {
            HStack(spacing: 12) {
                Text(PresetStyle(rawValue: preset.category)?.emoji ?? "🎵")
                    .font(.system(size: 20))
                    .frame(width: 36)

                VStack(alignment: .leading, spacing: 3) {
                    Text(preset.name)
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundColor(VitalColors.bodyText)
                    Text(preset.category)
                        .font(.system(size: 10))
                        .foregroundColor(VitalColors.labelText)
                }

                Spacer()

                Image(systemName: "play.circle")
                    .font(.system(size: 16))
                    .foregroundColor(VitalColors.accent.opacity(0.6))
            }
            .padding(.horizontal, 16).padding(.vertical, 12)
        }
        .buttonStyle(.plain)
    }

    // MARK: - Preview keyboard strip

    private var previewKeyboardStrip: some View {
        VStack(spacing: 0) {
            HStack(spacing: 10) {
                Text("PREVIEW")
                    .font(.system(size: 8, weight: .bold)).tracking(1.2)
                    .foregroundColor(VitalColors.labelText)
                Spacer()
                Button { playPreviewChord() } label: {
                    HStack(spacing: 4) {
                        Image(systemName: "play.fill").font(.system(size: 9))
                        Text("C maj").font(.system(size: 9, weight: .semibold))
                    }
                    .foregroundColor(VitalColors.accent)
                    .padding(.horizontal, 8).padding(.vertical, 4)
                    .background(VitalColors.body)
                    .cornerRadius(4)
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 12).padding(.vertical, 5)
            .background(VitalColors.bodyHeading)

            GeometryReader { geo in
                let whites = [60, 62, 64, 65, 67, 69, 71]
                let blacks: [(midi: Int, lw: Int)] = [
                    (61, 0), (63, 1), (66, 3), (68, 4), (70, 5)
                ]
                let gap: CGFloat = 1
                let ww = (geo.size.width - CGFloat(whites.count + 1) * gap) / CGFloat(whites.count)
                let bw = ww * 0.58
                let bh = geo.size.height * 0.62

                ZStack(alignment: .topLeading) {
                    Color(white: 0.10)
                    HStack(spacing: gap) {
                        ForEach(whites, id: \.self) { midi in
                            previewWhiteKey(midi: midi, w: ww, h: geo.size.height)
                        }
                    }
                    .padding(.leading, gap)
                    ForEach(blacks, id: \.midi) { bk in
                        previewBlackKey(
                            midi: bk.midi,
                            x: gap + CGFloat(bk.lw) * (ww + gap) + ww * 0.60,
                            w: bw, h: bh)
                    }
                }
            }
        }
        .frame(height: 90)
        .overlay(Rectangle().frame(height: 1)
            .foregroundColor(Color.white.opacity(0.10)), alignment: .top)
    }

    private func previewWhiteKey(midi: Int, w: CGFloat, h: CGFloat) -> some View {
        let pressed = previewNotes.contains(midi)
        return ZStack(alignment: .bottom) {
            RoundedRectangle(cornerRadius: 3)
                .fill(LinearGradient(
                    gradient: Gradient(stops: pressed
                        ? [.init(color: Color(red: 0.63, green: 0.53, blue: 1.0), location: 0),
                           .init(color: Color(red: 0.80, green: 0.72, blue: 1.0), location: 1)]
                        : [.init(color: Color(white: 0.90), location: 0),
                           .init(color: Color(white: 0.97), location: 0.4),
                           .init(color: Color(white: 0.84), location: 1)]),
                    startPoint: .top, endPoint: .bottom))
            RoundedRectangle(cornerRadius: 2)
                .fill(Color.black.opacity(pressed ? 0.06 : 0.18))
                .frame(height: 4)
        }
        .frame(width: w, height: h)
        .scaleEffect(pressed
            ? CGSize(width: 0.97, height: 0.97)
            : CGSize(width: 1.0,  height: 1.0), anchor: .bottom)
        .animation(.easeOut(duration: 0.06), value: pressed)
        .gesture(DragGesture(minimumDistance: 0)
            .onChanged { _ in
                if !previewNotes.contains(midi) {
                    previewNotes.insert(midi)
                    viewModel.noteOn(note: Int32(midi), velocity: 0.75)
                }
            }
            .onEnded { _ in
                previewNotes.remove(midi)
                viewModel.noteOff(Int32(midi))
            })
    }

    private func previewBlackKey(midi: Int, x: CGFloat, w: CGFloat, h: CGFloat) -> some View {
        let pressed = previewNotes.contains(midi)
        return ZStack(alignment: .bottom) {
            RoundedRectangle(cornerRadius: 3)
                .fill(LinearGradient(
                    gradient: Gradient(stops: pressed
                        ? [.init(color: Color(red: 0.50, green: 0.40, blue: 0.90), location: 0),
                           .init(color: Color(red: 0.22, green: 0.16, blue: 0.48), location: 1)]
                        : [.init(color: Color(white: 0.20), location: 0),
                           .init(color: Color(white: 0.06), location: 1)]),
                    startPoint: .top, endPoint: .bottom))
            RoundedRectangle(cornerRadius: 2)
                .fill(Color.white.opacity(pressed ? 0.0 : 0.08))
                .frame(height: h * 0.28)
        }
        .frame(width: w, height: h)
        .scaleEffect(pressed
            ? CGSize(width: 0.96, height: 0.95)
            : CGSize(width: 1.0,  height: 1.0), anchor: .bottom)
        .animation(.easeOut(duration: 0.06), value: pressed)
        .offset(x: x)
        .gesture(DragGesture(minimumDistance: 0)
            .onChanged { _ in
                if !previewNotes.contains(midi) {
                    previewNotes.insert(midi)
                    viewModel.noteOn(note: Int32(midi), velocity: 0.80)
                }
            }
            .onEnded { _ in
                previewNotes.remove(midi)
                viewModel.noteOff(Int32(midi))
            })
    }

    // MARK: - Helpers

    private func playPreviewChord() {
        previewChord.forEach { viewModel.noteOn(note: Int32($0), velocity: 0.72) }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.8) {
            previewChord.forEach { viewModel.noteOff(Int32($0)) }
        }
    }

    private func handleImport(_ result: Result<URL, Error>) {
        guard case .success(let url) = result else { return }
        let accessing = url.startAccessingSecurityScopedResource()
        let ext = url.pathExtension.lowercased()
        var isDir: ObjCBool = false
        FileManager.default.fileExists(atPath: url.path, isDirectory: &isDir)

        if isDir.boolValue {
            // Folder of .vital presets
            Task {
                do {
                    let count = try await manager.importFolder(from: url)
                    if accessing { url.stopAccessingSecurityScopedResource() }
                    bankImportResult = "Imported \(count) presets from folder."
                } catch {
                    if accessing { url.stopAccessingSecurityScopedResource() }
                    bankImportResult = error.localizedDescription
                }
            }
        } else if ext == "vitalbank" {
            Task {
                do {
                    let count = try await manager.importBank(from: url)
                    if accessing { url.stopAccessingSecurityScopedResource() }
                    bankImportResult = "Imported \(count) presets from bank."
                } catch {
                    if accessing { url.stopAccessingSecurityScopedResource() }
                    bankImportResult = error.localizedDescription
                }
            }
        } else if ext == "vital" {
            // Single .vital preset — load directly
            viewModel.allNotesOff()
            viewModel.loadVitalPreset(from: url)
            if accessing { url.stopAccessingSecurityScopedResource() }
        } else {
            // JSON preset library
            if let data = try? Data(contentsOf: url) { manager.importData(data) }
            if accessing { url.stopAccessingSecurityScopedResource() }
        }
    }
}

// MARK: - Pitch / Mod Wheel

struct WheelControl: View {
    let label: String
    @Binding var value: Float
    var springReturn: Bool = false
    var color: Color = VitalColors.accent

    @State private var dragStart: Float = 0.5

    var body: some View {
        VStack(spacing: 3) {
            Text(label)
                .font(.system(size: 7, weight: .bold)).tracking(0.5)
                .foregroundColor(VitalColors.labelText)

            ZStack {
                RoundedRectangle(cornerRadius: 6)
                    .fill(Color(white: 0.06))
                    .overlay(RoundedRectangle(cornerRadius: 6)
                        .stroke(Color.white.opacity(0.12), lineWidth: 1))

                GeometryReader { g in
                    let w = g.size.width, h = g.size.height
                    let ridgeSpacing: CGFloat = 7
                    let shift = CGFloat(value) * ridgeSpacing * 2

                    ZStack {
                        LinearGradient(
                            colors: [Color(white: 0.10), Color(white: 0.32), Color(white: 0.22), Color(white: 0.10)],
                            startPoint: .leading, endPoint: .trailing
                        )
                        .clipShape(RoundedRectangle(cornerRadius: 5))
                        .padding(.horizontal, 4)

                        Canvas { ctx, size in
                            let totalStripes = Int(size.height / ridgeSpacing) + 4
                            let offset = shift.truncatingRemainder(dividingBy: ridgeSpacing)
                            for i in 0...totalStripes {
                                let y = CGFloat(i) * ridgeSpacing - offset
                                if y < 0 || y > size.height { continue }
                                var p = Path()
                                p.move(to: CGPoint(x: 6, y: y))
                                p.addLine(to: CGPoint(x: size.width - 6, y: y))
                                ctx.stroke(p, with: .color(Color.white.opacity(0.10)), lineWidth: 1)
                            }
                        }
                        .padding(.horizontal, 4)
                        .clipShape(RoundedRectangle(cornerRadius: 5))

                        VStack(spacing: 0) {
                            Spacer(minLength: 0)
                            Rectangle()
                                .fill(color.opacity(0.30))
                                .frame(width: w - 8, height: max(2, h * CGFloat(value)))
                        }
                        .clipShape(RoundedRectangle(cornerRadius: 4))

                        Capsule()
                            .fill(color.opacity(0.90))
                            .shadow(color: color.opacity(0.55), radius: 3)
                            .frame(width: w - 8, height: 8)
                            .offset(y: (0.5 - CGFloat(value)) * (h - 16))
                    }
                    .frame(width: w, height: h)
                }
                .padding(4)
            }
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { g in
                        let delta = Float(-g.translation.height / 160)
                        value = max(0, min(1, dragStart + delta))
                    }
                    .onEnded { _ in
                        if springReturn {
                            withAnimation(.spring(response: 0.25, dampingFraction: 0.6)) {
                                value = 0.5
                            }
                        }
                        dragStart = value
                    }
            )
            .onAppear { dragStart = value }
        }
    }
}

// MARK: - AU Keyboard View

struct AUKeyboardView: View {
    let onNoteOn:      (Int32, Float) -> Void
    let onNoteOff:     (Int32) -> Void
    let onAllNotesOff: () -> Void

    @State private var activeNotes: Set<Int> = []
    @State private var octaveShift: Int = 0

    private let baseLowest  = 48
    private let baseHighest = 72

    private var lowestNote:  Int { baseLowest  + octaveShift * 12 }
    private var highestNote: Int { baseHighest + octaveShift * 12 }

    private var whiteNotes: [Int] {
        (lowestNote...highestNote).filter { [0,2,4,5,7,9,11].contains($0 % 12) }
    }
    private var blackNotes: [Int] {
        (lowestNote...highestNote).filter { [1,3,6,8,10].contains($0 % 12) }
    }

    var body: some View {
        HStack(spacing: 0) {
            // Compact octave strip (wheels moved to left macro column)
            VStack(spacing: 2) {
                Button {
                    if octaveShift < 2 {
                        onAllNotesOff(); activeNotes.removeAll()
                        octaveShift += 1
                    }
                } label: {
                    Image(systemName: "chevron.up")
                        .font(.system(size: 9, weight: .bold))
                        .foregroundColor(octaveShift < 2 ? VitalColors.accent : VitalColors.labelText)
                        .frame(width: 28, height: 18)
                        .background(VitalColors.bodyHeading).cornerRadius(2)
                }.buttonStyle(.plain)

                Text("C\(lowestNote / 12 - 1)")
                    .font(.system(size: 8, weight: .bold, design: .monospaced))
                    .foregroundColor(VitalColors.bodyText)

                Button {
                    if octaveShift > -2 {
                        onAllNotesOff(); activeNotes.removeAll()
                        octaveShift -= 1
                    }
                } label: {
                    Image(systemName: "chevron.down")
                        .font(.system(size: 9, weight: .bold))
                        .foregroundColor(octaveShift > -2 ? VitalColors.accent : VitalColors.labelText)
                        .frame(width: 28, height: 18)
                        .background(VitalColors.bodyHeading).cornerRadius(2)
                }.buttonStyle(.plain)
            }
            .frame(width: 40)
            .frame(maxHeight: .infinity)
            .background(VitalColors.headerBg)

            GeometryReader { geo in
                let w  = geo.size.width
                let h  = geo.size.height
                let ww = w / CGFloat(max(whiteNotes.count, 1))
                let bw = ww * 0.58
                let bh = h * 0.58

                ZStack(alignment: .topLeading) {
                    VitalColors.widgetBg
                    HStack(spacing: 1) {
                        ForEach(whiteNotes, id: \.self) { note in
                            whiteKey(note: note, width: ww - 1, height: h)
                        }
                    }
                    ForEach(blackNotes, id: \.self) { note in
                        blackKey(note: note,
                                 x: blackX(note, ww: ww, bw: bw),
                                 width: bw, height: bh)
                    }
                }
            }
        }
        .background(VitalColors.headerBg)
        .overlay(Rectangle().frame(height: 1)
            .foregroundColor(VitalColors.panelEdge), alignment: .top)
    }

    private func whiteKey(note: Int, width: CGFloat, height: CGFloat) -> some View {
        let pressed = activeNotes.contains(note)
        return ZStack(alignment: .top) {
            RoundedRectangle(cornerRadius: 4)
                .fill(LinearGradient(
                    colors: pressed
                        ? [Color(white: 0.72), Color(white: 0.82), Color(white: 0.78)]
                        : [Color(white: 0.97), Color(white: 0.91), Color(white: 0.84)],
                    startPoint: .top, endPoint: .bottom
                ))
            RoundedRectangle(cornerRadius: 4)
                .fill(Color.white.opacity(pressed ? 0.0 : 0.55))
                .frame(height: 3)
            VStack {
                Spacer()
                Rectangle().fill(Color.black.opacity(0.18)).frame(height: 5).cornerRadius(2)
            }
            HStack {
                Rectangle().fill(Color.black.opacity(0.15)).frame(width: 1)
                Spacer()
            }
            if pressed {
                VStack {
                    Spacer()
                    RoundedRectangle(cornerRadius: 3)
                        .fill(VitalColors.accent.opacity(0.45))
                        .frame(height: height * 0.22)
                }
            }
        }
        .frame(width: width, height: height)
        .scaleEffect(CGSize(width: 1, height: pressed ? 0.97 : 1.0), anchor: .top)
        .shadow(color: Color.black.opacity(0.4), radius: 2, x: 0, y: 2)
        .contentShape(Rectangle())
        .gesture(
            DragGesture(minimumDistance: 0)
                .onChanged { _ in
                    if !activeNotes.contains(note) {
                        activeNotes.insert(note)
                        onNoteOn(Int32(note), 0.78)
                    }
                }
                .onEnded { _ in
                    activeNotes.remove(note)
                    onNoteOff(Int32(note))
                }
        )
        .animation(.easeOut(duration: 0.06), value: pressed)
    }

    private func blackKey(note: Int, x: CGFloat, width: CGFloat, height: CGFloat) -> some View {
        let pressed = activeNotes.contains(note)
        return ZStack(alignment: .top) {
            RoundedRectangle(cornerRadius: 3)
                .fill(LinearGradient(
                    colors: pressed
                        ? [Color(white: 0.35), Color(white: 0.12)]
                        : [Color(white: 0.28), Color(white: 0.06)],
                    startPoint: .top, endPoint: .bottom
                ))
            HStack {
                Rectangle()
                    .fill(Color.white.opacity(pressed ? 0.04 : 0.18))
                    .frame(width: 2).cornerRadius(1)
                Spacer()
            }
            RoundedRectangle(cornerRadius: 3)
                .fill(Color.white.opacity(pressed ? 0.0 : 0.12))
                .frame(height: 4)
            VStack {
                Spacer()
                Rectangle().fill(Color.black.opacity(0.5)).frame(height: 3).cornerRadius(2)
            }
            if pressed {
                VStack {
                    Spacer()
                    RoundedRectangle(cornerRadius: 2)
                        .fill(VitalColors.accent.opacity(0.55))
                        .frame(height: height * 0.25)
                }
            }
        }
        .frame(width: width, height: height)
        .offset(x: x)
        .scaleEffect(CGSize(width: 1, height: pressed ? 0.96 : 1.0), anchor: .top)
        .shadow(color: Color.black.opacity(0.6), radius: 3, x: 0, y: 3)
        .contentShape(Rectangle())
        .gesture(
            DragGesture(minimumDistance: 0)
                .onChanged { _ in
                    if !activeNotes.contains(note) {
                        activeNotes.insert(note)
                        onNoteOn(Int32(note), 0.82)
                    }
                }
                .onEnded { _ in
                    activeNotes.remove(note)
                    onNoteOff(Int32(note))
                }
        )
        .animation(.easeOut(duration: 0.06), value: pressed)
        .zIndex(1)
    }

    private func blackX(_ note: Int, ww: CGFloat, bw: CGFloat) -> CGFloat {
        let whitesBefore = whiteNotes.filter { $0 < note }.count
        return CGFloat(whitesBefore) * ww - bw * 0.5
    }
}
