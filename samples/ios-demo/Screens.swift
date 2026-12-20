import UIKit
import GoogleMobileAds
import AppLovinSDK
@preconcurrency import PrebidMobileKMP

/// A small colored label, like the integration-kind tags of Prebid's demo.
func chip(_ text: String, _ color: UIColor) -> UILabel {
    let label = PaddedLabel()
    label.text = text
    label.font = .boldSystemFont(ofSize: 11)
    label.textColor = color
    label.backgroundColor = color.withAlphaComponent(0.12)
    label.layer.cornerRadius = 9
    label.layer.masksToBounds = true
    return label
}

final class PaddedLabel: UILabel {
    override func drawText(in rect: CGRect) { super.drawText(in: rect.inset(by: UIEdgeInsets(top: 2, left: 8, bottom: 2, right: 8))) }
    override var intrinsicContentSize: CGSize {
        let size = super.intrinsicContentSize
        return CGSize(width: size.width + 16, height: size.height + 4)
    }
}

// MARK: - Example list

/// The example list, like the main screen of Prebid's demo apps: filter by integration kind and ad format, search by
/// name, tap an example to open it.
final class ExamplesViewController: UITableViewController, UISearchResultsUpdating {
    private var kind: IntegrationKind? = DemoSettings.lastKind.flatMap(IntegrationKind.init(rawValue:))
    private var format: ExampleFormat? = DemoSettings.lastFormat.flatMap(ExampleFormat.init(rawValue:))
    private var query = ""
    private var shown: [Example] = []
    private let status = UILabel()
    private let kindButton = UIButton(type: .system)
    private let formatButton = UIButton(type: .system)

    override func viewDidLoad() {
        super.viewDidLoad()
        title = "Prebid KMP Demo"
        navigationItem.rightBarButtonItem = UIBarButtonItem(image: UIImage(systemName: "gearshape"), style: .plain, target: self, action: #selector(openSettings))
        navigationItem.rightBarButtonItem?.accessibilityLabel = "Settings"
        let search = UISearchController(searchResultsController: nil)
        search.searchResultsUpdater = self
        search.obscuresBackgroundDuringPresentation = false
        search.searchBar.placeholder = "Search examples"
        navigationItem.searchController = search
        navigationItem.hidesSearchBarWhenScrolling = false
        tableView.register(UITableViewCell.self, forCellReuseIdentifier: "example")
        tableView.tableHeaderView = header()
        refresh()
        PrebidStatus.observe { [weak self] status in self?.showStatus(status) }
    }

    private func header() -> UIView {
        status.font = .systemFont(ofSize: 12)
        status.textColor = .secondaryLabel
        status.text = "Prebid Server: initializing… · Prebid Mobile KMP \(PrebidMobile.shared.sdkVersion)"
        for button in [kindButton, formatButton] {
            var config = UIButton.Configuration.tinted()
            config.baseForegroundColor = Palette.prebid
            config.baseBackgroundColor = Palette.prebid
            config.image = UIImage(systemName: "chevron.down")
            config.imagePlacement = .trailing
            config.imagePadding = 4
            config.preferredSymbolConfigurationForImage = UIImage.SymbolConfiguration(pointSize: 10)
            button.configuration = config
            button.showsMenuAsPrimaryAction = true
        }
        updateMenus()
        let buttons = UIStackView(arrangedSubviews: [kindButton, formatButton])
        buttons.spacing = 8
        buttons.distribution = .fillEqually
        let column = UIStackView(arrangedSubviews: [status, buttons])
        column.axis = .vertical
        column.spacing = 8
        column.frame = CGRect(x: 0, y: 0, width: view.bounds.width, height: 76)
        column.isLayoutMarginsRelativeArrangement = true
        column.directionalLayoutMargins = NSDirectionalEdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16)
        return column
    }

    /// Pull-down menus, like the "Integration Kind" and "Ad Format" pickers of Prebid's demo.
    private func updateMenus() {
        let kinds = [UIAction(title: "All integrations", state: kind == nil ? .on : .off) { [weak self] _ in self?.select(kind: nil) }] +
            IntegrationKind.allCases.map { item in
                UIAction(title: item.rawValue, state: kind == item ? .on : .off) { [weak self] _ in self?.select(kind: item) }
            }
        kindButton.menu = UIMenu(children: kinds)
        kindButton.configuration?.title = kind?.rawValue ?? "All integrations"
        let formats = [UIAction(title: "All formats", state: format == nil ? .on : .off) { [weak self] _ in self?.select(format: nil) }] +
            ExampleFormat.allCases.map { item in
                UIAction(title: item.rawValue, state: format == item ? .on : .off) { [weak self] _ in self?.select(format: item) }
            }
        formatButton.menu = UIMenu(children: formats)
        formatButton.configuration?.title = format?.rawValue ?? "All formats"
    }

    private func select(kind: IntegrationKind?) {
        self.kind = kind
        DemoSettings.lastKind = kind?.rawValue
        updateMenus()
        refresh()
    }

    private func select(format: ExampleFormat?) {
        self.format = format
        DemoSettings.lastFormat = format?.rawValue
        updateMenus()
        refresh()
    }

    private func showStatus(_ result: PrebidMobileKMP.InitializationStatus) {
        let ok = result == PrebidMobileKMP.InitializationStatus.succeeded
        status.text = "Prebid Server: \(ok ? "ready" : result.name.lowercased()) · \(Catalog.examples.count) examples · SDK \(PrebidMobile.shared.sdkVersion)"
        status.textColor = ok ? Palette.success : Palette.error
    }

    func updateSearchResults(for searchController: UISearchController) {
        query = searchController.searchBar.text?.trimmingCharacters(in: .whitespaces) ?? ""
        refresh()
    }

    private func refresh() {
        shown = Catalog.examples.filter {
            (kind == nil || $0.kind == kind) && (format == nil || $0.format == format) &&
                (query.isEmpty || $0.title.localizedCaseInsensitiveContains(query) || $0.details.localizedCaseInsensitiveContains(query))
        }
        tableView.reloadData()
        tableView.backgroundView = shown.isEmpty ? {
            let label = UILabel()
            label.text = "No examples match."
            label.textAlignment = .center
            label.textColor = .secondaryLabel
            return label
        }() : nil
    }

    @objc private func openSettings() { navigationController?.pushViewController(SettingsViewController(), animated: true) }

    override func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int { shown.count }

    override func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
        let example = shown[indexPath.row]
        let cell = tableView.dequeueReusableCell(withIdentifier: "example", for: indexPath)
        cell.contentView.subviews.forEach { $0.removeFromSuperview() }
        cell.accessoryType = .disclosureIndicator
        let chips = UIStackView(arrangedSubviews: [chip(example.kind.rawValue, example.kind.color), chip(example.format.rawValue, .secondaryLabel), UIView()])
        chips.spacing = 6
        let title = UILabel()
        title.text = example.title
        title.font = .boldSystemFont(ofSize: 15)
        title.numberOfLines = 0
        let details = UILabel()
        details.text = example.details
        details.font = .systemFont(ofSize: 13)
        details.textColor = .secondaryLabel
        details.numberOfLines = 0
        let column = UIStackView(arrangedSubviews: [chips, title, details])
        column.axis = .vertical
        column.spacing = 4
        column.translatesAutoresizingMaskIntoConstraints = false
        cell.contentView.addSubview(column)
        NSLayoutConstraint.activate([
            column.topAnchor.constraint(equalTo: cell.contentView.topAnchor, constant: 10),
            column.bottomAnchor.constraint(equalTo: cell.contentView.bottomAnchor, constant: -10),
            column.leadingAnchor.constraint(equalTo: cell.contentView.layoutMarginsGuide.leadingAnchor),
            column.trailingAnchor.constraint(equalTo: cell.contentView.layoutMarginsGuide.trailingAnchor),
        ])
        cell.accessibilityLabel = example.title
        return cell
    }

    override func tableView(_ tableView: UITableView, didSelectRowAt indexPath: IndexPath) {
        tableView.deselectRow(at: indexPath, animated: true)
        navigationController?.pushViewController(ExampleViewController(example: shown[indexPath.row]), animated: true)
    }
}

// MARK: - One example

/// One example: the ad (or a Show button for full-screen ads), Reload, and the event log.
final class ExampleViewController: UIViewController, ExampleHost {
    private let example: Example
    private let ad: AdExample
    let container = UIView()
    private let showButton = UIButton(type: .system)
    private let logView = UITextView()
    private let logText = NSMutableAttributedString()
    /// The SDK's ad event stream, in the log next to the ad's own callbacks.
    private lazy var adEvents = AdEventLog { [weak self] event in self?.log("◆ \(event.summary)", .info) }
    private let clock: DateFormatter = {
        let formatter = DateFormatter()
        formatter.dateFormat = "HH:mm:ss.SSS"
        return formatter
    }()

    var viewController: UIViewController { self }
    var refreshSeconds: Int { DemoSettings.refreshSeconds }

    init(example: Example) {
        self.example = example
        self.ad = example.make()
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError() }

    override func viewDidLoad() {
        super.viewDidLoad()
        title = example.title
        navigationItem.largeTitleDisplayMode = .never
        view.backgroundColor = .systemGroupedBackground
        AdEvents.shared.addListener(listener: adEvents)

        let chips = UIStackView(arrangedSubviews: [chip(example.kind.rawValue, example.kind.color), chip(example.format.rawValue, .secondaryLabel), UIView()])
        chips.spacing = 6
        let details = UILabel()
        details.text = example.details
        details.font = .systemFont(ofSize: 13)
        details.textColor = .secondaryLabel
        details.numberOfLines = 0

        container.backgroundColor = .secondarySystemGroupedBackground
        container.layer.cornerRadius = 12
        container.heightAnchor.constraint(greaterThanOrEqualToConstant: ad.isFullScreen ? 64 : 120).isActive = true
        if ad.isFullScreen {
            let hint = UILabel()
            hint.text = "Full-screen ad: load it, then tap Show."
            hint.textColor = .secondaryLabel
            hint.font = .systemFont(ofSize: 14)
            hint.translatesAutoresizingMaskIntoConstraints = false
            container.addSubview(hint)
            NSLayoutConstraint.activate([hint.centerXAnchor.constraint(equalTo: container.centerXAnchor), hint.centerYAnchor.constraint(equalTo: container.centerYAnchor)])
        }

        func button(_ title: String, _ action: Selector, primary: Bool = false) -> UIButton {
            let button = primary ? showButton : UIButton(type: .system)
            var config: UIButton.Configuration = primary ? .filled() : .tinted()
            config.title = title
            config.baseBackgroundColor = Palette.prebid
            config.baseForegroundColor = primary ? .white : Palette.prebid
            button.configuration = config
            button.accessibilityIdentifier = title
            button.addTarget(self, action: action, for: .touchUpInside)
            return button
        }
        var buttons = [button("Reload", #selector(reload))]
        if ad.isFullScreen { buttons.append(button("Show", #selector(showAd), primary: true)) }
        buttons.append(button("Clear log", #selector(clearLog)))
        showButton.isEnabled = false
        let row = UIStackView(arrangedSubviews: buttons)
        row.spacing = 8
        row.distribution = .fillEqually

        let eventsTitle = UILabel()
        eventsTitle.text = "EVENTS"
        eventsTitle.font = .boldSystemFont(ofSize: 12)
        eventsTitle.textColor = .secondaryLabel
        logView.isEditable = false
        logView.backgroundColor = .secondarySystemGroupedBackground
        logView.layer.cornerRadius = 12
        logView.textContainerInset = UIEdgeInsets(top: 8, left: 6, bottom: 8, right: 6)
        logView.accessibilityIdentifier = "events"

        let column = UIStackView(arrangedSubviews: [chips, details, container, row, eventsTitle, logView])
        column.axis = .vertical
        column.spacing = 10
        column.setCustomSpacing(16, after: row)
        column.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(column)
        let guide = view.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            column.topAnchor.constraint(equalTo: guide.topAnchor, constant: 12),
            column.leadingAnchor.constraint(equalTo: guide.leadingAnchor, constant: 16),
            column.trailingAnchor.constraint(equalTo: guide.trailingAnchor, constant: -16),
            column.bottomAnchor.constraint(equalTo: guide.bottomAnchor, constant: -12),
        ])
        reload()
    }

    @objc private func reload() {
        setReady(false)
        if !ad.isFullScreen { container.subviews.forEach { $0.removeFromSuperview() } }
        log("Loading \(example.title)")
        ad.load(self)
    }

    @objc private func showAd() {
        log("Show")
        showButton.isEnabled = false
        ad.show(self)
    }

    @objc private func clearLog() {
        logText.setAttributedString(NSAttributedString())
        logView.attributedText = logText
    }

    func log(_ event: String, _ kind: EventKind) {
        guard Thread.isMainThread else { return DispatchQueue.main.async { self.log(event, kind) } }
        print("[demo] [\(example.kind.rawValue)] \(event)")
        let font = UIFont.monospacedSystemFont(ofSize: 11, weight: .regular)
        let color: UIColor
        switch kind {
        case .info: color = .label
        case .success: color = Palette.success
        case .error: color = Palette.error
        }
        logText.append(NSAttributedString(string: clock.string(from: Date()) + "  ", attributes: [.font: font, .foregroundColor: UIColor.secondaryLabel]))
        logText.append(NSAttributedString(string: event + "\n", attributes: [.font: font, .foregroundColor: color]))
        logView.attributedText = logText
        logView.scrollRangeToVisible(NSRange(location: logText.length, length: 0))
    }

    func setReady(_ ready: Bool) {
        guard Thread.isMainThread else { return DispatchQueue.main.async { self.setReady(ready) } }
        showButton.isEnabled = ready && ad.isFullScreen
    }

    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        // Popped (not covered by a full-screen ad): release the ad.
        if isMovingFromParent {
            AdEvents.shared.removeListener(listener: adEvents)
            ad.destroy()
        }
    }
}

// MARK: - Settings

/// The demo's settings: banner refresh, SDK log level and privacy signals, plus what the app is connected to.
final class SettingsViewController: UITableViewController {
    private enum Row { case refresh, debugLogs, gdpr, coppa, sharedId, info(String, String) }
    private let sections: [(String, [Row], String?)] = [
        ("Banners", [.refresh], "Applies to banners opened after the change. The SDK's minimum is 30 s."),
        ("SDK", [.debugLogs], "Prebid and AppLovin logs in the device console."),
        ("Privacy", [.gdpr, .coppa, .sharedId], "GDPR and COPPA go into regs of every bid request. With GDPR on and no consent string, the test server may return no bids."),
        ("About", [
            .info("Prebid Mobile KMP", PrebidMobile.shared.sdkVersion),
            .info("Based on Prebid Mobile", PrebidMobile.shared.prebidMobileVersion),
            .info("Prebid Server", Demo.server),
            .info("Account", Demo.account),
            .info("Google Mobile Ads", { let v = MobileAds.shared.versionNumber; return "\(v.majorVersion).\(v.minorVersion).\(v.patchVersion)" }()),
            .info("AppLovin", ALSdk.version()),
        ], nil),
    ]

    init() { super.init(style: .insetGrouped) }
    required init?(coder: NSCoder) { fatalError() }

    override func viewDidLoad() {
        super.viewDidLoad()
        title = "Settings"
        navigationItem.largeTitleDisplayMode = .never
    }

    override func numberOfSections(in tableView: UITableView) -> Int { sections.count }
    override func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int { sections[section].1.count }
    override func tableView(_ tableView: UITableView, titleForHeaderInSection section: Int) -> String? { sections[section].0 }
    override func tableView(_ tableView: UITableView, titleForFooterInSection section: Int) -> String? { sections[section].2 }

    override func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
        let cell = UITableViewCell(style: .subtitle, reuseIdentifier: nil)
        cell.selectionStyle = .none
        var content = cell.defaultContentConfiguration()
        switch sections[indexPath.section].1[indexPath.row] {
        case .refresh:
            let seconds = DemoSettings.refreshSeconds
            content.text = seconds == 0 ? "Auto refresh: off" : "Auto refresh: every \(seconds) s"
            let stepper = UIStepper()
            stepper.minimumValue = 0
            stepper.maximumValue = 120
            stepper.stepValue = 15
            stepper.value = Double(seconds)
            stepper.addAction(UIAction { [weak self] action in
                guard let stepper = action.sender as? UIStepper else { return }
                // Off, then 30…120 s: the SDK's minimum is 30 s.
                var value = Int(stepper.value)
                if value > 0 && value < 30 { value = stepper.value > Double(DemoSettings.refreshSeconds) ? 30 : 0 }
                stepper.value = Double(value)
                DemoSettings.refreshSeconds = value
                self?.tableView.reloadRows(at: [indexPath], with: .none)
            }, for: .valueChanged)
            cell.accessoryView = stepper
        case .debugLogs:
            content.text = "Debug logs"
            cell.accessoryView = toggle(DemoSettings.debugLogs) { DemoSettings.debugLogs = $0 }
        case .gdpr:
            content.text = "Subject to GDPR"
            cell.accessoryView = toggle(DemoSettings.gdprApplies) { DemoSettings.gdprApplies = $0 }
        case .coppa:
            content.text = "Subject to COPPA"
            cell.accessoryView = toggle(DemoSettings.coppa) { DemoSettings.coppa = $0 }
        case .sharedId:
            content.text = "Send SharedID"
            cell.accessoryView = toggle(DemoSettings.sharedId) { DemoSettings.sharedId = $0 }
        case let .info(label, value):
            content.text = label
            content.secondaryText = value
            content.textProperties.font = .systemFont(ofSize: 12)
            content.textProperties.color = .secondaryLabel
            content.secondaryTextProperties.font = .boldSystemFont(ofSize: 14)
            content.secondaryTextProperties.color = .label
        }
        cell.contentConfiguration = content
        return cell
    }

    private func toggle(_ on: Bool, _ change: @escaping (Bool) -> Void) -> UISwitch {
        let toggle = UISwitch()
        toggle.isOn = on
        toggle.onTintColor = Palette.prebid
        toggle.addAction(UIAction { action in
            guard let toggle = action.sender as? UISwitch else { return }
            change(toggle.isOn)
            DemoSettings.apply()
        }, for: .valueChanged)
        return toggle
    }
}

/// Hears the SDK's ad events (`AdEvents`, KMP only) for an example's log.
final class AdEventLog: NSObject, AdEventListener {
    private let handler: (AdEvent) -> Void
    init(_ handler: @escaping (AdEvent) -> Void) { self.handler = handler }
    func onAdEvent(event: AdEvent) { handler(event) }
}

extension AdEvent {
    /// One line: its name and what it knows, e.g. `auction_response · appnexus 0.10 USD · 320x50 · 212 ms`.
    var summary: String {
        var parts = [name]
        if let bidder {
            parts.append([bidder, price.map { String(format: "%.2f", $0.doubleValue) }, currency].compactMap { $0 }.joined(separator: " "))
        }
        if let width, let height { parts.append("\(width)x\(height)") }
        if let latencyMillis { parts.append("\(latencyMillis) ms") }
        if let durationMillis { parts.append("in view \(durationMillis) ms") }
        if let exposure { parts.append("\(Int(exposure.doubleValue * 100))% seen") }
        if let errorCode { parts.append(errorCode.name) }
        return parts.joined(separator: " · ")
    }
}
