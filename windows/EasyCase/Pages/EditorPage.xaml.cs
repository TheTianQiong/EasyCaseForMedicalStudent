using EasyCase.Core;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Input;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Windows.System;
using Windows.UI.Core;
using DispatcherQueueTimer = Microsoft.UI.Dispatching.DispatcherQueueTimer;

namespace EasyCase.Pages;

public sealed partial class EditorPage : Page
{
    private sealed class FieldBinding
    {
        public FieldDef Field = null!;
        public SectionDef Section = null!;
        public TextBox? Box;
        public Action<string>? SetExternal;
        public Action? Refresh;
        public FrameworkElement? Anchor;
    }

    private AppStore Store => App.Store;
    private CaseRecord? _record;
    private Template? _template;

    // Layout hosts
    private ScrollViewer _formScroll = null!;
    private StackPanel _formPanel = null!;
    private StackPanel _tocPanel = null!;
    private StackPanel _centerTabs = null!;
    private StackPanel _checklistPanel = null!;
    private ScrollViewer _checklistScroll = null!;
    private Border _aiCard = null!;
    private Border _aiScrim = null!;
    private Grid _aiHost = null!;
    private InfoBar _toast = null!;
    private DispatcherQueueTimer? _toastTimer;

    // Top bar
    private TextBlock _topName = null!;
    private TextBlock _topSub = null!;
    private TextBlock _topProgressText = null!;
    private TextBlock _topProgressRight = null!;
    private ProgressBar _topProgress = null!;
    private Button _aiToggleButton = null!;

    // Form state
    private readonly Dictionary<string, FieldBinding> _bindings = new();
    private readonly Dictionary<string, FrameworkElement> _fieldAnchors = new();
    private readonly Dictionary<string, FrameworkElement> _sectionCards = new();
    private readonly Dictionary<string, TextBlock> _sectionCounters = new();
    private StackPanel _quickActionsHost = null!;
    private TextBlock? _patientCountText;
    private TextBlock? _patientSummaryText;
    private FontIcon? _patientChevron;
    private StackPanel? _patientBody;
    private Border? _patientCard;
    private int _centerTab;
    private bool _patientExpanded = true;
    private bool _guideOpen = true;
    private bool _suppressEdits;
    private bool _aiVisible = false;

    // 层级折叠 / 右侧滑动条状态
    private readonly HashSet<string> _collapsedSections = new();
    private readonly HashSet<string> _collapsedFields = new();
    private readonly HashSet<string> _prefillOpen = new();
    private string _railSubSectionId = "";
    private Border? _railHost;
    private Border? _railSubHost;
    private StackPanel? _railEntriesHost;
    private string _railActiveId = "";
    private string _railPressedId = "";
    private uint _railPointerId;
    private Windows.Foundation.Point _railDownPoint;
    private bool _railSubOpened;
    private string _railLastScrubbedId = "";
    private DispatcherQueueTimer? _railHoldTimer;
    private DispatcherQueueTimer? _railActiveTimer;
    private string? _layoutRecordId;

    public EditorPage()
    {
        InitializeComponent();
        Loaded += (_, _) => BuildPage();
        Unloaded += (_, _) => { _toastTimer?.Stop(); _railActiveTimer?.Stop(); _railHoldTimer?.Stop(); };
    }

    // =====================================================================
    // Page skeleton
    // =====================================================================

    private void BuildPage()
    {
        _record = Store.Current;
        _template = _record is null ? null : Store.TemplateFor(_record.TemplateId);
        RootGrid.Children.Clear();
        RootGrid.RowDefinitions.Clear();
        RootGrid.ColumnDefinitions.Clear();

        if (_record is null || _template is null)
        {
            var empty = new StackPanel { Spacing = 12, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center };
            empty.Children.Add(Ui.Txt("没有正在编辑的病历", "M3Headline"));
            empty.Children.Add(Ui.SecondaryButton("返回工作台", (_, _) =>
            {
                Store.CloseEditor();
                App.MainWindow?.BackToHome();
            }, Ico.Back));
            RootGrid.Children.Add(empty);
            return;
        }

        _bindings.Clear();
        _fieldAnchors.Clear();
        _sectionCards.Clear();
        _sectionCounters.Clear();
        _guideOpen = false;
        if (_layoutRecordId != _record.Id)
        {
            _layoutRecordId = _record.Id;
            _collapsedSections.Clear();
            _collapsedFields.Clear();
            _prefillOpen.Clear();
            _railSubSectionId = "";
            _railPressedId = "";
            _railPointerId = 0;
            _railHoldTimer?.Stop();
        }
        ResetConsultIfRecordChanged();

        RootGrid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        RootGrid.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });

        RootGrid.Children.Add(BuildTopBar());

        var body = new Grid { Margin = new Thickness(24, 0, 24, 18), ColumnSpacing = 14 };
        body.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(216) });
        body.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        Grid.SetRow(body, 1);
        RootGrid.Children.Add(body);

        // Left: table of contents
        _tocPanel = new StackPanel { Spacing = 2 };
        var tocScroll = new ScrollViewer { Content = _tocPanel, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled };
        var tocCard = new Border
        {
            Background = Ui.Brush("M3CardBrush"),
            BorderBrush = Ui.Brush("M3OutlineSoftBrush"),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(20),
            Padding = new Thickness(10),
            Child = tocScroll,
        };
        Grid.SetColumn(tocCard, 0);
        body.Children.Add(tocCard);

        // Main area: tabs + form / checklist (takes the full remaining width; AI lives in a slide-over drawer)
        var center = new Grid { RowSpacing = 8 };
        center.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        center.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
        _centerTabs = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, Margin = new Thickness(2, 0, 0, 0) };
        center.Children.Add(_centerTabs);

        _formPanel = new StackPanel { Spacing = 14, Margin = new Thickness(0, 0, 8, 0) };
        _formScroll = new ScrollViewer
        {
            Content = _formPanel,
            VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
            HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
            Margin = new Thickness(0, 0, 58, 0),
        };
        _formScroll.ViewChanged += (_, _) => UpdateRailActive();
        Grid.SetRow(_formScroll, 1);
        center.Children.Add(_formScroll);

        _checklistPanel = new StackPanel { Spacing = 12, Margin = new Thickness(0, 0, 10, 0) };
        _checklistScroll = new ScrollViewer { Content = _checklistPanel, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, Visibility = Visibility.Collapsed };
        Grid.SetRow(_checklistScroll, 1);
        center.Children.Add(_checklistScroll);

        // Right: level-2 sub-item panel (opens to the left of the rail when a section node is pressed/slid left)
        _railSubHost = new Border
        {
            Width = 224,
            MaxHeight = 640,
            HorizontalAlignment = HorizontalAlignment.Right,
            VerticalAlignment = VerticalAlignment.Center,
            Margin = new Thickness(0, 0, 70, 0),
            Background = Ui.Brush("M3CardBrush"),
            BorderBrush = Ui.Brush("M3OutlineSoftBrush"),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(18),
            Padding = new Thickness(12, 10, 12, 12),
            Visibility = Visibility.Collapsed,
        };
        try
        {
            _railSubHost.Shadow = new ThemeShadow();
            _railSubHost.Translation = new System.Numerics.Vector3(0, 0, 24);
        }
        catch { }
        Grid.SetRow(_railSubHost, 1);
        center.Children.Add(_railSubHost);

        // Right: level-1 section scrubber rail
        _railEntriesHost = new StackPanel { Spacing = 0 };
        _railHost = new Border
        {
            Width = 56,
            HorizontalAlignment = HorizontalAlignment.Right,
            VerticalAlignment = VerticalAlignment.Stretch,
            Margin = new Thickness(0, 6, 8, 10),
            Background = Ui.Brush("M3CardBrush"),
            BorderBrush = Ui.Brush("M3OutlineSoftBrush"),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(16),
            Padding = new Thickness(3, 6, 3, 6),
            Child = _railEntriesHost,
            IsHitTestVisible = true,
        };
        ToolTipService.SetToolTip(_railHost, "点按或上下滑动跳转大项；在某个大项上按住向左滑动（或长按）展开小项");
        _railHost.PointerPressed += RailHost_PointerPressed;
        _railHost.PointerMoved += RailHost_PointerMoved;
        _railHost.PointerReleased += RailHost_PointerReleased;
        _railHost.PointerCaptureLost += RailHost_PointerCaptureLost;
        _railHost.PointerCanceled += RailHost_PointerCaptureLost;
        _railHost.SizeChanged += (_, _) => { LayoutRailNodes(); UpdateRailActive(); };
        Grid.SetRow(_railHost, 1);
        center.Children.Add(_railHost);

        Grid.SetColumn(center, 1);
        body.Children.Add(center);

        // Right: AI assistant slide-over drawer (does not squeeze the form)
        _aiScrim = new Border
        {
            Background = Ui.Solid("#73000000"),
            Visibility = Visibility.Collapsed,
            IsHitTestVisible = true,
        };
        _aiScrim.Tapped += (_, _) =>
        {
            _aiVisible = false;
            ApplyAiVisibility();
        };
        Grid.SetRow(_aiScrim, 1);
        RootGrid.Children.Add(_aiScrim);

        _aiHost = new Grid();
        _aiCard = new Border
        {
            Width = 560,
            HorizontalAlignment = HorizontalAlignment.Right,
            VerticalAlignment = VerticalAlignment.Stretch,
            Margin = new Thickness(0, 0, 18, 18),
            Background = Ui.Brush("M3CardBrush"),
            BorderBrush = Ui.Brush("M3OutlineSoftBrush"),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(24),
            Child = _aiHost,
            Visibility = Visibility.Collapsed,
        };
        try
        {
            _aiCard.Shadow = new ThemeShadow();
            _aiCard.Translation = new System.Numerics.Vector3(0, 0, 32);
        }
        catch
        {
            // shadow is decorative only
        }
        Grid.SetRow(_aiCard, 1);
        RootGrid.Children.Add(_aiCard);

        // Toast overlay
        _toast = new InfoBar { IsOpen = false, IsClosable = true, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Top, MaxWidth = 640, Margin = new Thickness(0, 6, 0, 0) };
        Canvas.SetZIndex(_toast, 60);
        Grid.SetRow(_toast, 1);
        RootGrid.Children.Add(_toast);

        BuildForm();
        BuildChecklistContent();
        RefreshAllUi();
        RefreshAiPanel();
        ApplyAiVisibility();
    }

    private UIElement BuildTopBar()
    {
        var bar = new Grid { Margin = new Thickness(24, 12, 24, 10), ColumnSpacing = 12 };
        bar.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        bar.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        bar.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        bar.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        bar.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

        var back = Ui.IconButton(Ico.Back, "返回工作台（自动保存）", (_, _) =>
        {
            Store.CloseEditor();
            App.MainWindow?.BackToHome();
        });
        bar.Children.Add(back);

        var title = new StackPanel { Spacing = 0, VerticalAlignment = VerticalAlignment.Center };
        _topName = new TextBlock { Text = string.IsNullOrWhiteSpace(_record!.Patient.Name) ? "未命名患者" : _record.Patient.Name, FontSize = 19, FontWeight = FontWeights.Bold, Foreground = Ui.Brush("M3OnSurfaceBrush"), TextTrimming = TextTrimming.CharacterEllipsis, MaxLines = 1 };
        _topSub = new TextBlock { Text = _template!.Name, FontSize = 12, Foreground = Ui.Brush("M3TextSecondaryBrush"), MaxLines = 1, TextTrimming = TextTrimming.CharacterEllipsis };
        title.Children.Add(_topName);
        title.Children.Add(_topSub);
        Grid.SetColumn(title, 1);
        bar.Children.Add(title);

        var progressStack = new StackPanel { Spacing = 3, Width = 250, VerticalAlignment = VerticalAlignment.Center };
        var progRow = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
        _topProgressText = new TextBlock { Text = "必填 0/0", FontSize = 12, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush") };
        _topProgressRight = new TextBlock { Text = "", FontSize = 11.5, Foreground = Ui.Brush("M3TextSecondaryBrush") };
        Grid.SetColumn(_topProgressRight, 1);
        progRow.Children.Add(_topProgressText);
        progRow.Children.Add(_topProgressRight);
        progressStack.Children.Add(progRow);
        _topProgress = Ui.Progress(0);
        progressStack.Children.Add(_topProgress);
        Grid.SetColumn(progressStack, 2);
        bar.Children.Add(progressStack);

        var exportBtn = Ui.SecondaryButton("分享 / 导出", async (_, _) => await ShowPreviewDialogAsync(), Ico.Share);
        exportBtn.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(exportBtn, 3);
        bar.Children.Add(exportBtn);

        _aiToggleButton = Ui.PrimaryButton("AI 助手", (_, _) =>
        {
            _aiVisible = !_aiVisible;
            ApplyAiVisibility();
        }, Ico.Sparkle);
        _aiToggleButton.VerticalAlignment = VerticalAlignment.Center;
        ToolTipService.SetToolTip(_aiToggleButton, "打开 AI 助手：审核、补全、润色与问答（不占用病历表单空间）");
        Grid.SetColumn(_aiToggleButton, 4);
        bar.Children.Add(_aiToggleButton);
        return bar;
    }

    private void ApplyAiVisibility()
    {
        if (_aiCard is null || _aiScrim is null) return;
        _aiCard.Visibility = _aiVisible ? Visibility.Visible : Visibility.Collapsed;
        _aiScrim.Visibility = _aiVisible ? Visibility.Visible : Visibility.Collapsed;
        if (_aiToggleButton is not null) _aiToggleButton.Content = _aiVisible ? "收起 AI 面板" : "AI 助手";
    }

    private void RefreshAllUi()
    {
        RefreshProgress();
        RefreshQuickActions();
        RefreshToc();
        RefreshCenterTabs();
        RefreshComputed();
        UpdatePatientHeader();
        RefreshRail();
        RefreshRailSub();
    }

    // =====================================================================
    // Form building
    // =====================================================================

    private void BuildForm()
    {
        _bindings.Clear();
        _fieldAnchors.Clear();
        _sectionCards.Clear();
        _sectionCounters.Clear();
        _formPanel.Children.Clear();

        _formPanel.Children.Add(BuildPatientCard());

        _quickActionsHost = new StackPanel { Spacing = 8 };
        _formPanel.Children.Add(_quickActionsHost);

        for (var i = 0; i < _template!.Sections.Count; i++)
        {
            var section = _template.Sections[i];
            var card = BuildSectionCard(section, i);
            _sectionCards[section.Id] = card;
            _formPanel.Children.Add(card);
            // AI 智能问诊入口：位于「主诉」与「现病史」两部分之间，一次采集现病史/专科问诊/既往史等章节。
            if (section.Id == "chief" && _template.Sections.Any(x => x.Id == "hpi"))
                _formPanel.Children.Add(BuildAiConsultEntryCard());
        }

        _formPanel.Children.Add(new TextBlock
        {
            Text = "内容修改后自动保存 · 右侧滑动条可快速定位大项，在节点上按住向左滑（或长按）展开小项 · 章节/字段/常用预填项均可收起展开 · 长文本可点「窗口编辑」 · 右上角可切换 AI 面板",
            FontSize = 11.5, Foreground = Ui.Brush("M3TextSecondaryBrush"), Margin = new Thickness(4, 2, 0, 0),
        });
        RefreshRail();
        RefreshRailSub();
    }

    private void RebuildFormPreservingScroll()
    {
        var offset = _formScroll.VerticalOffset;
        MarkAiStale();
        BuildForm();
        RefreshProgress();
        RefreshQuickActions();
        RefreshToc();
        RefreshCenterTabs();
        RefreshComputed();
        UpdatePatientHeader();
        ScheduleAiRefresh();
        DispatcherQueue.TryEnqueue(() =>
        {
            _formScroll.ChangeView(null, offset, null, true);
            ScheduleRailActiveUpdate();
        });
    }

    // ---------------------------------------------------------- patient card

    private Border BuildPatientCard()
    {
        var p = _record!.Patient;
        var card = new Border
        {
            Background = Ui.Brush("M3CardBrush"),
            BorderBrush = Ui.Brush("M3OutlineSoftBrush"),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(20),
            Padding = new Thickness(16, 12, 16, 14),
        };
        _patientCard = card;
        var accent = Ui.AccentColor(_template!.Accent);
        var outer = new StackPanel { Spacing = 8 };

        // Header (click to collapse/expand)
        var headerGrid = Ui.Columns((0, GridUnitType.Auto), (1, GridUnitType.Star), (0, GridUnitType.Auto));
        headerGrid.ColumnSpacing = 12;
        var avatar = Ui.Avatar(_template.Accent, _template.ShortName, 40);
        headerGrid.Children.Add(avatar);
        var titleStack = new StackPanel { Spacing = 1, VerticalAlignment = VerticalAlignment.Center };
        var titleRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        titleRow.Children.Add(new TextBlock { Text = "患者基本信息", FontSize = 15, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush") });
        _patientCountText = new TextBlock { Text = "0/3", FontSize = 12, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3TextSecondaryBrush"), VerticalAlignment = VerticalAlignment.Center };
        titleRow.Children.Add(_patientCountText);
        titleStack.Children.Add(titleRow);
        _patientSummaryText = new TextBlock { Text = "", FontSize = 12, Foreground = Ui.Brush("M3TextSecondaryBrush") };
        titleStack.Children.Add(_patientSummaryText);
        Grid.SetColumn(titleStack, 1);
        headerGrid.Children.Add(titleStack);
        _patientChevron = Ui.Glyph(_patientExpanded ? Ico.Up : Ico.Down, 14, Ui.Brush("M3TextSecondaryBrush"));
        _patientChevron.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(_patientChevron, 2);
        headerGrid.Children.Add(_patientChevron);
        var headerButton = new Button
        {
            Content = headerGrid,
            Background = new SolidColorBrush(Microsoft.UI.Colors.Transparent),
            BorderThickness = new Thickness(0),
            Padding = new Thickness(2, 2, 2, 2),
            CornerRadius = new CornerRadius(12),
            HorizontalAlignment = HorizontalAlignment.Stretch,
            HorizontalContentAlignment = HorizontalAlignment.Stretch,
        };
        headerButton.Click += (_, _) =>
        {
            _patientExpanded = !_patientExpanded;
            if (_patientBody is not null) _patientBody.Visibility = _patientExpanded ? Visibility.Visible : Visibility.Collapsed;
            if (_patientChevron is not null) _patientChevron.Glyph = _patientExpanded ? Ico.Up : Ico.Down;
        };
        outer.Children.Add(headerButton);

        var body = new StackPanel { Spacing = 10, Visibility = _patientExpanded ? Visibility.Visible : Visibility.Collapsed };
        _patientBody = body;

        // Row 1: name + age + unit
        var row1 = Ui.Columns((1.3, GridUnitType.Star), (1, GridUnitType.Star), (0, GridUnitType.Auto));
        row1.ColumnSpacing = 10;
        row1.Children.Add(BuildPatientTextBox(p.Name, "姓名 *", (info, v) => info.Name = v, "patient.name", "如：张三"));
        var ageStack = new StackPanel { Spacing = 4 };
        ageStack.Children.Add(Ui.Label("年龄 *"));
        var ageRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
        var ageBox = Ui.Input(p.Age, "45");
        ageBox.Width = 72;
        ageBox.TextChanged += (_, _) =>
        {
            if (_suppressEdits) return;
            Store.Mutate(rec => rec.Patient.Age = ageBox.Text.Trim());
            OnPatientEdited();
        };
        _fieldAnchors["patient.age"] = ageBox;
        ageRow.Children.Add(ageBox);
        foreach (var unit in Store.Catalog.PatientFields.AgeUnits)
        {
            var captured = unit;
            ageRow.Children.Add(Ui.ChipButton(unit.Label, p.AgeUnit == unit.Code, (_, _) =>
            {
                Store.Mutate(rec => rec.Patient.AgeUnit = captured.Code);
                MarkAiStale();
                RebuildFormPreservingScroll();
            }));
        }
        ageStack.Children.Add(ageRow);
        Grid.SetColumn(ageStack, 1);
        row1.Children.Add(ageStack);
        // Keep row compact: third column empty
        body.Children.Add(row1);

        // Row 2: gender + marital
        var row2 = Ui.Columns((1, GridUnitType.Star), (1.2, GridUnitType.Star));
        row2.ColumnSpacing = 14;
        var genderStack = new StackPanel { Spacing = 4 };
        genderStack.Children.Add(Ui.Label("性别 *"));
        var genderWrap = new WrapPanel { HorizontalSpacing = 6, VerticalSpacing = 6 };
        foreach (var g in Store.Catalog.PatientFields.Genders)
        {
            var captured = g;
            genderWrap.Children.Add(Ui.ChipButton(g.Label, p.Gender == g.Code, (_, _) =>
            {
                Store.Mutate(rec => rec.Patient.Gender = captured.Code);
                RebuildFormPreservingScroll();
            }));
        }
        _fieldAnchors["patient.gender"] = genderWrap;
        genderStack.Children.Add(genderWrap);
        row2.Children.Add(genderStack);

        var maritalStack = new StackPanel { Spacing = 4 };
        maritalStack.Children.Add(Ui.Label("婚姻状况"));
        var maritalWrap = new WrapPanel { HorizontalSpacing = 6, VerticalSpacing = 6 };
        foreach (var status in Store.Catalog.PatientFields.MaritalStatuses)
        {
            var captured = status;
            maritalWrap.Children.Add(Ui.ChipButton(status, p.MaritalStatus == status, (_, _) =>
            {
                Store.Mutate(rec => rec.Patient.MaritalStatus = captured);
                MarkAiStale();
                RebuildFormPreservingScroll();
            }));
        }
        maritalStack.Children.Add(maritalWrap);
        Grid.SetColumn(maritalStack, 1);
        row2.Children.Add(maritalStack);
        body.Children.Add(row2);

        // Row 3: occupation + ethnicity + birthplace
        var row3 = Ui.Columns((1, GridUnitType.Star), (0.7, GridUnitType.Star), (1.3, GridUnitType.Star));
        row3.ColumnSpacing = 10;
        row3.Children.Add(BuildPatientTextBox(p.Occupation, "职业", (info, v) => info.Occupation = v, null, "如：工人 / 学生 / 退休"));
        var ethnicity = BuildPatientTextBox(p.Ethnicity, "民族", (info, v) => info.Ethnicity = v, null, "如：汉族");
        Grid.SetColumn(ethnicity, 1);
        row3.Children.Add(ethnicity);
        var birth = BuildPatientTextBox(p.BirthPlace, "出生地", (info, v) => info.BirthPlace = v, null, "如：江苏南京");
        Grid.SetColumn(birth, 2);
        row3.Children.Add(birth);
        body.Children.Add(row3);

        // Row 4: address
        body.Children.Add(BuildPatientTextBox(p.Address, "现住址", (info, v) => info.Address = v, null, "省市区街道门牌号"));

        // Row 5: dates + today chip
        var row5 = Ui.Columns((1, GridUnitType.Star), (1, GridUnitType.Star), (0, GridUnitType.Auto));
        row5.ColumnSpacing = 10;
        var admit = BuildPatientTextBox(p.AdmissionDate, "入院日期", (info, v) => info.AdmissionDate = v, null, "YYYY-MM-DD");
        row5.Children.Add(admit);
        var recDate = BuildPatientTextBox(p.RecordDate, "记录日期", (info, v) => info.RecordDate = v, null, "YYYY-MM-DD");
        Grid.SetColumn(recDate, 1);
        row5.Children.Add(recDate);
        var todayChip = Ui.ActionChip("填今天 " + RecordEngine.TodayYmd(), (_, _) =>
        {
            var today = RecordEngine.TodayYmd();
            _suppressEdits = true;
            admit.Text = today;
            recDate.Text = today;
            _suppressEdits = false;
            Store.Mutate(rec => { rec.Patient.AdmissionDate = today; rec.Patient.RecordDate = today; });
            MarkAiStale();
            OnPatientEdited();
        });
        todayChip.VerticalAlignment = VerticalAlignment.Bottom;
        todayChip.Margin = new Thickness(0, 0, 0, 3);
        Grid.SetColumn(todayChip, 2);
        row5.Children.Add(todayChip);
        body.Children.Add(row5);

        // Row 6: source + reliability
        var row6 = Ui.Columns((1, GridUnitType.Star), (1, GridUnitType.Star));
        row6.ColumnSpacing = 14;
        var sourceStack = new StackPanel { Spacing = 4 };
        sourceStack.Children.Add(Ui.Label("病史陈述者"));
        var sourceWrap = new WrapPanel { HorizontalSpacing = 6, VerticalSpacing = 6 };
        foreach (var source in Store.Catalog.PatientFields.Sources)
        {
            var captured = source;
            sourceWrap.Children.Add(Ui.ChipButton(source, p.Source == source, (_, _) =>
            {
                Store.Mutate(rec => rec.Patient.Source = captured);
                MarkAiStale();
                RebuildFormPreservingScroll();
            }));
        }
        sourceStack.Children.Add(sourceWrap);
        row6.Children.Add(sourceStack);
        var relStack = new StackPanel { Spacing = 4 };
        relStack.Children.Add(Ui.Label("可靠程度"));
        var relWrap = new WrapPanel { HorizontalSpacing = 6, VerticalSpacing = 6 };
        foreach (var rel in Store.Catalog.PatientFields.Reliabilities)
        {
            var captured = rel;
            relWrap.Children.Add(Ui.ChipButton(rel, p.Reliability == rel, (_, _) =>
            {
                Store.Mutate(rec => rec.Patient.Reliability = captured);
                MarkAiStale();
                RebuildFormPreservingScroll();
            }));
        }
        relStack.Children.Add(relWrap);
        Grid.SetColumn(relStack, 1);
        row6.Children.Add(relStack);
        body.Children.Add(row6);

        // Row 7: institution, ward, bed, recorder
        var row7 = Ui.Columns((1.4, GridUnitType.Star), (1, GridUnitType.Star), (0.7, GridUnitType.Star), (1.1, GridUnitType.Star));
        row7.ColumnSpacing = 10;
        row7.Children.Add(BuildPatientTextBox(p.Institution, "实习医院 / 科室", (info, v) => info.Institution = v, null, ""));
        var ward = BuildPatientTextBox(p.Ward, "病区", (info, v) => info.Ward = v, null, "");
        Grid.SetColumn(ward, 1);
        row7.Children.Add(ward);
        var bed = BuildPatientTextBox(p.BedNo, "床号", (info, v) => info.BedNo = v, null, "");
        Grid.SetColumn(bed, 2);
        row7.Children.Add(bed);
        var recorder = BuildPatientTextBox(p.Recorder, "记录者（学生）", (info, v) => info.Recorder = v, null, "");
        Grid.SetColumn(recorder, 3);
        row7.Children.Add(recorder);
        body.Children.Add(row7);

        body.Children.Add(new TextBlock
        {
            Text = "姓名、性别、年龄为必填项。民族、出生地、现住址、医院、病区、床号与记录者仅用于本地导出，不会发送给 AI。",
            FontSize = 11.5, Foreground = Ui.Brush("M3TextSecondaryBrush"), TextWrapping = TextWrapping.Wrap,
        });
        outer.Children.Add(body);
        card.Child = outer;
        return card;
    }

    private TextBox BuildPatientTextBox(string value, string header, Action<PatientInfo, string> setter, string? anchorKey, string placeholder)
    {
        var box = Ui.Input(value, placeholder).WithHeader(header);
        box.TextChanged += (_, _) =>
        {
            if (_suppressEdits) return;
            var text = box.Text;
            Store.Mutate(rec => setter(rec.Patient, text));
            OnPatientEdited();
        };
        if (anchorKey is not null) _fieldAnchors[anchorKey] = box;
        return box;
    }

    private void OnPatientEdited()
    {
        MarkAiStale();
        UpdatePatientHeader();
        RefreshProgress();
        RefreshQuickActions();
        RefreshToc();
        ScheduleAiRefresh();
    }

    private void UpdatePatientHeader()
    {
        var p = _record!.Patient;
        var gender = Store.Catalog.PatientFields.Genders.FirstOrDefault(g => g.Code == p.Gender)?.Label ?? "性别未填";
        var unit = Store.Catalog.PatientFields.AgeUnits.FirstOrDefault(u => u.Code == p.AgeUnit)?.Label ?? "";
        var age = string.IsNullOrWhiteSpace(p.Age) ? "年龄未填" : p.Age.Trim() + unit;
        var name = string.IsNullOrWhiteSpace(p.Name) ? "未命名患者" : p.Name.Trim();
        if (_topName is not null) _topName.Text = name;
        if (_patientSummaryText is not null) _patientSummaryText.Text = $"{name} · {gender} · {age}";
    }

    // ---------------------------------------------------------- section card

    private Border BuildSectionCard(SectionDef section, int index)
    {
        var card = new Border
        {
            Background = Ui.Brush("M3CardBrush"),
            BorderBrush = Ui.Brush("M3OutlineSoftBrush"),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(20),
            Padding = new Thickness(16, 14, 16, 16),
        };
        var stack = new StackPanel { Spacing = 10 };
        var collapsed = _collapsedSections.Contains(section.Id);

        var head = Ui.Columns((0, GridUnitType.Auto), (1, GridUnitType.Star), (0, GridUnitType.Auto));
        head.ColumnSpacing = 10;
        var badge = new Border
        {
            Width = 28, Height = 28, CornerRadius = new CornerRadius(14),
            Background = Ui.Brush("M3PrimaryContainerBrush"), VerticalAlignment = VerticalAlignment.Top,
            Child = new TextBlock
            {
                Text = (index + 1).ToString(), FontSize = 12, FontWeight = FontWeights.SemiBold,
                Foreground = Ui.Brush("M3OnPrimaryContainerBrush"),
                HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center,
            },
        };
        head.Children.Add(badge);
        var titleStack = new StackPanel { Spacing = 2 };
        var titleRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        titleRow.Children.Add(new TextBlock { Text = section.Title, FontSize = 16, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush") });
        var counter = new TextBlock { Text = "", FontSize = 12, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3TextSecondaryBrush"), VerticalAlignment = VerticalAlignment.Center };
        _sectionCounters[section.Id] = counter;
        titleRow.Children.Add(counter);
        titleStack.Children.Add(titleRow);
        if (section.Subtitle.Length > 0 && !collapsed) titleStack.Children.Add(Ui.Caption(section.Subtitle));
        Grid.SetColumn(titleStack, 1);
        head.Children.Add(titleStack);
        var chevron = Ui.Glyph(collapsed ? Ico.Down : Ico.Up, 14, Ui.Brush("M3TextSecondaryBrush"));
        chevron.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(chevron, 2);
        head.Children.Add(chevron);
        var headerButton = new Button
        {
            Content = head,
            Background = new SolidColorBrush(Microsoft.UI.Colors.Transparent),
            BorderThickness = new Thickness(0),
            Padding = new Thickness(0),
            MinHeight = 0,
            MinWidth = 0,
            HorizontalAlignment = HorizontalAlignment.Stretch,
            HorizontalContentAlignment = HorizontalAlignment.Stretch,
        };
        ToolTipService.SetToolTip(headerButton, collapsed ? "点击展开本节" : "点击收起本节");
        headerButton.Click += (_, _) =>
        {
            if (!_collapsedSections.Remove(section.Id)) _collapsedSections.Add(section.Id);
            RebuildFormPreservingScroll();
        };
        stack.Children.Add(headerButton);

        if (collapsed)
        {
            var fieldCount = section.Fields.Count(f => f.Type != "computed");
            stack.Children.Add(Ui.Caption($"已收起 · 点击标题展开 {fieldCount} 个字段"));
            card.Child = stack;
            return card;
        }

        var normalFields = section.Fields.Where(f => !string.IsNullOrWhiteSpace(f.Normal) && f.Type != "computed" && RecordEngine.IsApplicable(f, _record!.Patient)).ToList();
        var actions = new WrapPanel { HorizontalSpacing = 8, VerticalSpacing = 6 };
        if (section.Id == "hpi")
        {
            actions.Children.Add(Ui.ActionChip(_guideOpen ? "收起引导式采集" : "引导式采集", (_, _) =>
            {
                _guideOpen = !_guideOpen;
                RebuildFormPreservingScroll();
            }, Ico.Edit));
        }
        if (normalFields.Count > 0)
        {
            actions.Children.Add(Ui.ActionChip("一键正常", async (_, _) => await ApplyNormalAsync(section, normalFields), Ico.Check));
        }
        actions.Children.Add(Ui.ActionChip("清空本节", async (_, _) =>
        {
            var hasAny = section.Fields.Any(f => f.Type != "computed" && !string.IsNullOrWhiteSpace(RecordEngine.ValueOf(_record!.Values, f.Id)));
            if (!hasAny)
            {
                ShowToast($"「{section.Title}」当前没有已填写内容", InfoBarSeverity.Informational);
                return;
            }
            if (await Ui.ConfirmAsync($"清空「{section.Title}」？", "将清空本节所有已填写内容，且无法撤销。", "清空", danger: true))
            {
                ClearSection(section);
            }
        }));
        stack.Children.Add(actions);

        if (section.Id == "hpi" && _guideOpen) stack.Children.Add(BuildGuidePanel());

        foreach (var field in section.Fields)
        {
            stack.Children.Add(BuildFieldControl(section, field));
        }
        card.Child = stack;
        return card;
    }

    private UIElement BuildGuidePanel()
    {
        var stack = new StackPanel { Spacing = 8 };
        stack.Children.Add(new TextBlock { Text = "引导式采集 · 按提示填写后一键合成", FontSize = 13.5, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnPrimaryContainerBrush") });
        stack.Children.Add(Ui.Caption("只需要填写知道的片段；合成后可继续在现病史中修改。病程可直接输入数字并选择单位（数字键盘输入），引导内容仅本机保存，不会出现在病历正文中，也不会发送给 AI。"));
        foreach (var step in Store.Catalog.HpiGuide)
        {
            var captured = step;
            if (step.Key == RecordEngine.GuideOnset)
            {
                stack.Children.Add(Ui.Label("起病时间：病程（数字）+ 单位，自动组合为「数字+单位+前」"));
                var onsetRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
                var num = RecordEngine.ValueOf(_record!.Values, RecordEngine.GuideOnsetNum);
                var numBox = Ui.Input(num, "如 3", multiline: false).WithHeader("病程");
                numBox.Width = 110;
                numBox.InputScope = new InputScope { Names = { new InputScopeName(InputScopeNameValue.Number) } };
                numBox.TextChanged += (_, _) =>
                {
                    if (_suppressEdits) return;
                    var text = numBox.Text ?? "";
                    var filtered = new string(text.Where(ch => char.IsDigit(ch) || ch == '.').ToArray());
                    if (filtered.Length > 5) filtered = filtered[..5];
                    if (filtered != text)
                    {
                        _suppressEdits = true;
                        numBox.Text = filtered;
                        numBox.SelectionStart = filtered.Length;
                        _suppressEdits = false;
                    }
                    Store.Mutate(rec => rec.Values[RecordEngine.GuideOnsetNum] = filtered);
                };
                onsetRow.Children.Add(numBox);
                var unitWrap = new WrapPanel { HorizontalSpacing = 6, VerticalSpacing = 6, VerticalAlignment = VerticalAlignment.Center };
                var currentUnit = RecordEngine.ValueOf(_record.Values, RecordEngine.GuideOnsetUnit);
                if (currentUnit.Length == 0) currentUnit = "天";
                foreach (var unit in new[] { "分钟", "小时", "天", "周", "月", "年" })
                {
                    var u = unit;
                    unitWrap.Children.Add(Ui.ChipButton(u, currentUnit == u, (_, _) =>
                    {
                        Store.Mutate(rec => rec.Values[RecordEngine.GuideOnsetUnit] = u);
                        RebuildFormPreservingScroll();
                    }));
                }
                onsetRow.Children.Add(unitWrap);
                stack.Children.Add(onsetRow);
                var triggerBox = Ui.Input(RecordEngine.ValueOf(_record.Values, RecordEngine.GuideOnset), "如：受凉后出现发热；或：情绪激动时（女性注意与月经、妊娠的关系）", multiline: true, minHeight: 38).WithHeader("起病诱因与具体情况");
                triggerBox.MaxHeight = 96;
                triggerBox.TextChanged += (_, _) =>
                {
                    if (_suppressEdits) return;
                    Store.Mutate(rec => rec.Values[captured.Key] = triggerBox.Text);
                };
                stack.Children.Add(triggerBox);
                stack.Children.Add(BuildVoiceButton(
                    () => RecordEngine.ValueOf(_record.Values, captured.Key),
                    text => { triggerBox.Text = Dictation.Append(RecordEngine.ValueOf(_record.Values, captured.Key), text); }));
                continue;
            }
            var box = Ui.Input(RecordEngine.ValueOf(_record!.Values, step.Key), RecordEngine.DisplayTemplate(step.Placeholder), multiline: true, minHeight: 38).WithHeader(step.Label);
            box.MaxHeight = 96;
            box.TextChanged += (_, _) =>
            {
                if (_suppressEdits) return;
                Store.Mutate(rec => rec.Values[captured.Key] = box.Text);
            };
            stack.Children.Add(box);
            stack.Children.Add(BuildVoiceButton(
                () => RecordEngine.ValueOf(_record!.Values, captured.Key),
                text => { box.Text = Dictation.Append(RecordEngine.ValueOf(_record!.Values, captured.Key), text); }));
        }
        stack.Children.Add(Ui.PrimaryButton("合成现病史草稿", async (_, _) => await GenerateHpiAsync(), Ico.Sparkle));
        return Ui.SoftPanel(stack, Ui.Brush("M3PrimaryContainerBrush"), 14, 16);
    }

    // ---------------------------------------------------------- field controls

    private FrameworkElement BuildFieldControl(SectionDef section, FieldDef field)
    {
        var record = _record!;
        var value = RecordEngine.ValueOf(record.Values, field.Id);
        var label = field.Label + (field.Required && field.Type != "computed" ? " *" : "");
        var container = new StackPanel { Spacing = 4 };

        if (field.Type == "computed")
        {
            var grid = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
            var texts = new StackPanel { Spacing = 0, VerticalAlignment = VerticalAlignment.Center };
            texts.Children.Add(new TextBlock { Text = field.Label, FontSize = 12.5, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3TextSecondaryBrush") });
            texts.Children.Add(Ui.Caption("由身高、体重自动计算"));
            grid.Children.Add(texts);
            var valText = new TextBlock
            {
                Text = RecordEngine.ComputedDisplay(field, record.Values), FontSize = 17, FontWeight = FontWeights.SemiBold,
                Foreground = Ui.Brush("M3PrimaryBrush"), VerticalAlignment = VerticalAlignment.Center,
            };
            Grid.SetColumn(valText, 1);
            grid.Children.Add(valText);
            container.Children.Add(Ui.SoftPanel(grid, Ui.Brush("M3SurfaceVariantBrush"), 10, 12));
            _bindings[field.Id] = new FieldBinding
            {
                Field = field, Section = section, Anchor = container,
                Refresh = () => valText.Text = RecordEngine.ComputedDisplay(field, _record!.Values),
            };
            _fieldAnchors[field.Id] = container;
            return container;
        }

        if (field.AppliesTo == "female" && record.Patient.Gender != "female")
        {
            var note = "「" + field.Label + "」仅女性填写，当前不适用" + (string.IsNullOrWhiteSpace(record.Patient.Gender) ? "（请先在上方选择性别）" : "");
            container.Children.Add(Ui.SoftPanel(new TextBlock { Text = note, FontSize = 12, Foreground = Ui.Brush("M3TextSecondaryBrush"), TextWrapping = TextWrapping.Wrap }, Ui.Brush("M3SurfaceVariantBrush"), 10, 12));
            _fieldAnchors[field.Id] = container;
            return container;
        }

        var collapsed = _collapsedFields.Contains(field.Id);
        var body = new StackPanel { Spacing = 4 };

        var header = Ui.Columns((0, GridUnitType.Auto), (1, GridUnitType.Star), (0, GridUnitType.Auto));
        header.ColumnSpacing = 6;
        var togglePanel = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 4, VerticalAlignment = VerticalAlignment.Center };
        togglePanel.Children.Add(Ui.Glyph(collapsed ? Ico.Down : Ico.Up, 12, Ui.Brush("M3TextSecondaryBrush")));
        var toggle = new Button
        {
            Content = togglePanel,
            Background = new SolidColorBrush(Microsoft.UI.Colors.Transparent),
            BorderThickness = new Thickness(0),
            Padding = new Thickness(4, 2, 4, 2),
            MinHeight = 0,
            MinWidth = 0,
            VerticalAlignment = VerticalAlignment.Center,
        };
        ToolTipService.SetToolTip(toggle, collapsed ? "展开字段" : "收起字段");
        toggle.Click += (_, _) =>
        {
            if (!_collapsedFields.Remove(field.Id)) _collapsedFields.Add(field.Id);
            RebuildFormPreservingScroll();
        };
        header.Children.Add(toggle);

        var titleStack = new StackPanel { Spacing = 0, VerticalAlignment = VerticalAlignment.Center };
        var titleRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
        titleRow.Children.Add(new TextBlock
        {
            Text = label, FontSize = 13, FontWeight = FontWeights.SemiBold,
            Foreground = Ui.Brush("M3OnSurfaceBrush"), TextTrimming = TextTrimming.CharacterEllipsis, MaxLines = 1,
        });
        if (field.Suggestions.Count > 0) titleRow.Children.Add(Ui.Caption($"预填 {field.Suggestions.Count}"));
        titleStack.Children.Add(titleRow);
        if (collapsed)
        {
            titleStack.Children.Add(new TextBlock
            {
                Text = ValuePreview(value), FontSize = 11.5, Foreground = Ui.Brush("M3TextSecondaryBrush"),
                TextTrimming = TextTrimming.CharacterEllipsis, MaxLines = 1,
            });
        }
        Grid.SetColumn(titleStack, 1);
        header.Children.Add(titleStack);

        if (field.Type == "textarea" || (field.Type == "text" && value.Length > 40))
        {
            var editBtn = Ui.ActionChip("窗口编辑", async (_, _) => await ShowFieldPopupAsync(field), Ico.Edit);
            editBtn.Padding = new Thickness(8, 4, 8, 4);
            editBtn.MinHeight = 0;
            editBtn.VerticalAlignment = VerticalAlignment.Center;
            ToolTipService.SetToolTip(editBtn, "在小窗口中输入较多内容");
            Grid.SetColumn(editBtn, 2);
            header.Children.Add(editBtn);
        }
        container.Children.Add(header);
        if (!collapsed) container.Children.Add(body);

        if (field.Type is "multi" or "select")
        {
            var isMulti = field.Type == "multi";
            if (field.Hint.Length > 0) body.Children.Add(Ui.Caption(field.Hint));
            var chipHost = new WrapPanel { HorizontalSpacing = 6, VerticalSpacing = 6 };
            body.Children.Add(chipHost);
            var extraHost = new StackPanel();
            body.Children.Add(extraHost);

            void RefreshChips()
            {
                chipHost.Children.Clear();
                extraHost.Children.Clear();
                var current = RecordEngine.ValueOf(_record!.Values, field.Id);
                var selected = isMulti ? RecordEngine.ParseMulti(current) : (current.Length > 0 ? new List<string> { current } : new List<string>());
                foreach (var option in field.Options)
                {
                    var captured = option;
                    var isSelected = selected.Contains(option);
                    chipHost.Children.Add(Ui.ChipButton(option, isSelected, (_, _) =>
                    {
                        var cur = RecordEngine.ValueOf(_record!.Values, field.Id);
                        string next;
                        if (isMulti) next = RecordEngine.ToggleMulti(cur, captured, field.Options);
                        else next = cur == captured ? "" : captured;
                        ApplyExternalValue(field.Id, next);
                    }));
                }
                if (!isMulti && current.Length > 0 && !field.Options.Contains(current))
                {
                    extraHost.Children.Add(Ui.Caption($"当前值：{current}（不在预设选项中，可重新点选）"));
                }
            }

            RefreshChips();
            _bindings[field.Id] = new FieldBinding { Field = field, Section = section, SetExternal = _ => RefreshChips(), Anchor = container };
            _fieldAnchors[field.Id] = container;
            return container;
        }

        var multiline = field.Type == "textarea";
        var rows = field.Rows ?? (multiline ? 3 : 1);
        var box = Ui.Input(value, RecordEngine.DisplayTemplate(field.Placeholder), multiline, multiline ? Math.Max(50, rows * 24) : 0);
        if (multiline)
        {
            box.MaxHeight = 420;
            ScrollViewer.SetVerticalScrollBarVisibility(box, ScrollBarVisibility.Auto);
        }
        else if (field.Type is "number" or "decimal")
        {
            box.InputScope = new InputScope { Names = { new InputScopeName(InputScopeNameValue.Number) } };
        }

        if (field.Type == "date")
        {
            var dateGrid = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
            dateGrid.ColumnSpacing = 8;
            dateGrid.Children.Add(box);
            var today = Ui.ActionChip("今天", (_, _) =>
            {
                var ymd = RecordEngine.TodayYmd();
                ApplyExternalValue(field.Id, ymd);
            });
            today.VerticalAlignment = VerticalAlignment.Center;
            Grid.SetColumn(today, 1);
            dateGrid.Children.Add(today);
            body.Children.Add(dateGrid);
        }
        else
        {
            body.Children.Add(box);
        }

        if (field.Type is "text" or "textarea")
        {
            body.Children.Add(BuildVoiceButton(
                () => RecordEngine.ValueOf(_record!.Values, field.Id),
                text => ApplyExternalValue(field.Id, Dictation.Append(RecordEngine.ValueOf(_record!.Values, field.Id), text))));
        }

        if (field.Hint.Length > 0 && field.Type != "textarea") body.Children.Add(Ui.Caption(field.Hint));

        box.TextChanged += (_, _) =>
        {
            if (_suppressEdits) return;
            var v = box.Text;
            if (RecordEngine.ValueOf(_record!.Values, field.Id) == v) return;
            Store.Mutate(rec => rec.Values[field.Id] = v);
            OnFieldEdited(field.Id);
        };

        var binding = new FieldBinding
        {
            Field = field, Section = section, Box = box, Anchor = container,
            SetExternal = v =>
            {
                if (box.Text != v) box.Text = v;
            },
        };
        _bindings[field.Id] = binding;
        _fieldAnchors[field.Id] = container;

        if (field.Suggestions.Count > 0)
        {
            var open = _prefillOpen.Contains(field.Id);
            var preview = string.Join("、", field.Suggestions.Take(3).Select(RecordEngine.DisplayTemplate));
            if (preview.Length > 44) preview = preview[..44] + "…";
            var prefillToggle = Ui.ActionChip(
                open ? $"常用预填项（{field.Suggestions.Count}）· 收起" : $"常用预填项（{field.Suggestions.Count}）· 展开",
                (_, _) =>
                {
                    if (!_prefillOpen.Remove(field.Id)) _prefillOpen.Add(field.Id);
                    RebuildFormPreservingScroll();
                },
                open ? Ico.Up : Ico.Down);
            prefillToggle.Padding = new Thickness(8, 4, 8, 4);
            prefillToggle.MinHeight = 0;
            prefillToggle.HorizontalAlignment = HorizontalAlignment.Left;
            body.Children.Add(prefillToggle);
            if (open)
            {
                var wrap = new WrapPanel { HorizontalSpacing = 6, VerticalSpacing = 6, Margin = new Thickness(0, 2, 0, 0) };
                foreach (var suggestion in field.Suggestions)
                {
                    var captured = suggestion;
                    wrap.Children.Add(Ui.ActionChip(RecordEngine.DisplayTemplate(suggestion), async (_, _) =>
                    {
                        string? piece = captured;
                        if (RecordEngine.HasNumToken(captured))
                        {
                            piece = await FillNumberTokensAsync(captured);
                            if (piece is null) return;
                        }
                        var current = RecordEngine.ValueOf(_record!.Values, field.Id);
                        ApplyExternalValue(field.Id, RecordEngine.ApplySuggestion(field, current, piece));
                    }));
                }
                body.Children.Add(wrap);
            }
            else
            {
                body.Children.Add(Ui.Caption("预填：" + preview + (field.Suggestions.Count > 3 ? " 等" : "")));
            }
        }
        return container;
    }

    private async Task ShowFieldPopupAsync(FieldDef field)
    {
        if (_record is null) return;
        var initial = RecordEngine.ValueOf(_record.Values, field.Id);
        var box = Ui.Input(initial, RecordEngine.DisplayTemplate(field.Placeholder), multiline: true, minHeight: 220);
        box.MaxHeight = 420;
        ScrollViewer.SetVerticalScrollBarVisibility(box, ScrollBarVisibility.Auto);
        var stack = new StackPanel { Spacing = 8, MinWidth = 520 };
        if (field.Hint.Length > 0) stack.Children.Add(Ui.Caption(field.Hint));
        stack.Children.Add(box);
        var countText = Ui.Caption($"{initial.Length} 字 · 保存后自动写回病历");
        box.TextChanged += (_, _) => countText.Text = $"{(box.Text ?? "").Length} 字 · 保存后自动写回病历";
        stack.Children.Add(countText);
        stack.Children.Add(BuildVoiceButton(
            () => box.Text ?? "",
            text =>
            {
                var appended = Dictation.Append(box.Text ?? "", text);
                box.Text = appended;
                box.SelectionStart = appended.Length;
            }));
        var dialog = new ContentDialog
        {
            XamlRoot = RootGrid.XamlRoot,
            Title = $"窗口编辑 · {field.Label}",
            Content = stack,
            PrimaryButtonText = "保存",
            CloseButtonText = "取消",
            DefaultButton = ContentDialogButton.Primary,
        };
        var result = await dialog.ShowAsync();
        if (result != ContentDialogResult.Primary) return;
        var text = box.Text ?? "";
        if (RecordEngine.ValueOf(_record!.Values, field.Id) == text) return;
        ApplyExternalValue(field.Id, text);
        RebuildFormPreservingScroll();
    }

    private static string ValuePreview(string value)
    {
        var clean = (value ?? "").Replace('\n', ' ').Trim();
        if (clean.Length == 0) return "未填写";
        return clean.Length > 60 ? clean[..60] + "…" : clean;
    }

    /// <summary>Prompts for each {{num}} token in a suggestion using a numeric keyboard, then returns the filled template.</summary>
    private async Task<string?> FillNumberTokensAsync(string template)
    {
        var total = RecordEngine.CountNumTokens(template);
        var nums = new List<string>();
        for (var i = 0; i < total; i++)
        {
            var hint = RecordEngine.NumTokenUnitHint(template, i);
            var box = new TextBox
            {
                PlaceholderText = hint.Length > 0 ? $"数字（单位：{hint}）" : "请输入数字",
                InputScope = new InputScope { Names = { new InputScopeName(InputScopeNameValue.Number) } },
                CornerRadius = new CornerRadius(10),
                MaxWidth = 260,
                HorizontalAlignment = HorizontalAlignment.Left,
                Header = hint.Length > 0 ? $"数字（单位：{hint}）" : "数字",
            };
            var filtering = false;
            box.TextChanged += (_, _) =>
            {
                if (filtering) return;
                var text = box.Text ?? "";
                var filtered = new string(text.Where(ch => char.IsDigit(ch) || ch == '.').ToArray());
                if (filtered.Length > 6) filtered = filtered[..6];
                if (filtered != text)
                {
                    filtering = true;
                    box.Text = filtered;
                    box.SelectionStart = filtered.Length;
                    filtering = false;
                }
            };
            var stack = new StackPanel { Spacing = 8, MinWidth = 420 };
            stack.Children.Add(Ui.Caption($"「{RecordEngine.DisplayTemplate(template)}」"));
            stack.Children.Add(box);
            var dialog = new ContentDialog
            {
                XamlRoot = RootGrid.XamlRoot,
                Title = total > 1 ? $"输入数字（{i + 1}/{total}）" : "输入数字",
                Content = stack,
                PrimaryButtonText = i + 1 >= total ? "填入" : "下一步",
                CloseButtonText = "取消",
                DefaultButton = ContentDialogButton.Primary,
                IsPrimaryButtonEnabled = false,
            };
            box.TextChanged += (_, _) => dialog.IsPrimaryButtonEnabled = (box.Text ?? "").Trim().Length > 0;
            var result = await dialog.ShowAsync();
            if (result != ContentDialogResult.Primary) return null;
            nums.Add((box.Text ?? "").Trim());
        }
        return RecordEngine.FillNumTokens(template, nums);
    }

    // ---------------------------------------------------------- edits & sync

    private void ApplyExternalValue(string fieldId, string newValue, bool refresh = true)
    {
        if (!_bindings.TryGetValue(fieldId, out var binding)) return;
        _suppressEdits = true;
        Store.Mutate(rec => rec.Values[fieldId] = newValue);
        binding.SetExternal?.Invoke(newValue);
        _suppressEdits = false;
        if (refresh) OnFieldEdited(fieldId);
    }

    private void OnFieldEdited(string fieldId)
    {
        MarkAiStale();
        RefreshProgress();
        RefreshQuickActions();
        RefreshToc();
        RefreshCenterTabs();
        RefreshComputed();
        ScheduleAiRefresh();
    }

    private void OnBatchEdited()
    {
        MarkAiStale();
        RefreshProgress();
        RefreshQuickActions();
        RefreshToc();
        RefreshCenterTabs();
        RefreshComputed();
        if (_aiTab == 0) RefreshAiPanel();
        else ScheduleAiRefresh();
    }

    private void RefreshComputed()
    {
        foreach (var binding in _bindings.Values)
        {
            binding.Refresh?.Invoke();
        }
    }

    private void SetValuesBatch(IEnumerable<(string FieldId, string Value)> changes)
    {
        var list = changes.ToList();
        _suppressEdits = true;
        Store.Mutate(rec =>
        {
            foreach (var (id, value) in list) rec.Values[id] = value;
        });
        foreach (var (id, value) in list)
        {
            if (_bindings.TryGetValue(id, out var binding)) binding.SetExternal?.Invoke(value);
        }
        _suppressEdits = false;
    }

    private async Task ApplyNormalAsync(SectionDef section, List<FieldDef> normalFields)
    {
        var hasAny = normalFields.Any(f => !string.IsNullOrWhiteSpace(RecordEngine.ValueOf(_record!.Values, f.Id)) && RecordEngine.ValueOf(_record.Values, f.Id).Trim() != (f.Normal ?? "").Trim());
        if (hasAny)
        {
            var ok = await Ui.ConfirmAsync("填入正常结果？", $"「{section.Title}」已有填写内容，将用正常结果覆盖其中 {normalFields.Count} 个可预设字段（数值类字段不受影响）。是否继续？", "填入正常");
            if (!ok) return;
        }
        SetValuesBatch(normalFields.Select(f => (f.Id, f.Normal ?? "")));
        OnBatchEdited();
        ShowToast($"已填入 {normalFields.Count} 项正常结果，请结合查体实际修改异常项");
    }

    private void ClearSection(SectionDef section)
    {
        var ids = section.Fields.Where(f => f.Type != "computed").Select(f => f.Id).ToList();
        _suppressEdits = true;
        Store.Mutate(rec =>
        {
            foreach (var id in ids) rec.Values.Remove(id);
        });
        foreach (var id in ids)
        {
            if (_bindings.TryGetValue(id, out var binding)) binding.SetExternal?.Invoke("");
        }
        _suppressEdits = false;
        OnBatchEdited();
        ShowToast($"已清空「{section.Title}」");
    }

    private async Task GenerateHpiAsync()
    {
        var text = RecordEngine.ComposeHpi(_record!.Values);
        if (text.Length == 0)
        {
            ShowToast("请先填写至少一项引导式采集内容", InfoBarSeverity.Warning);
            return;
        }
        var current = RecordEngine.ValueOf(_record.Values, "hpi.story").Trim();
        if (current.Length > 0 && current != text)
        {
            var ok = await Ui.ConfirmAsync("替换现病史内容？", "现病史已有内容，合成草稿会覆盖当前文本。是否继续？", "替换", danger: true);
            if (!ok) return;
        }
        _guideOpen = false;
        ApplyExternalValue("hpi.story", text, refresh: false);
        RebuildFormPreservingScroll();
        ShowToast("已生成现病史草稿，请结合病情修改");
    }

    // =====================================================================
    // Progress, quick actions, TOC, center tabs
    // =====================================================================

    private TemplateProgress Progress() => RecordEngine.Progress(_record!, _template!);

    private void RefreshProgress()
    {
        if (_record is null || _template is null) return;
        var prog = Progress();
        if (_topProgressText is not null) _topProgressText.Text = $"必填 {prog.RequiredDone}/{prog.RequiredTotal} · {prog.Percent}%";
        if (_topProgressRight is not null) _topProgressRight.Text = $"问诊重点 {prog.HighDone}/{prog.HighTotal}";
        if (_topProgress is not null) _topProgress.Value = prog.RequiredRatio;
        if (_topSub is not null) _topSub.Text = $"{_template.Name} · 必填 {prog.RequiredDone}/{prog.RequiredTotal} · 重点问诊 {prog.HighDone}/{prog.HighTotal}";

        if (_patientCountText is not null)
        {
            var done = prog.SectionDone.TryGetValue("patient", out var d) ? d : 0;
            var total = prog.SectionTotal.TryGetValue("patient", out var t) ? t : 3;
            _patientCountText.Text = $"{done}/{total}";
            _patientCountText.Foreground = done == total ? Ui.Brush("M3SuccessBrush") : Ui.Brush("M3TextSecondaryBrush");
        }
        foreach (var (id, counter) in _sectionCounters)
        {
            var total = prog.SectionTotal.TryGetValue(id, out var t) ? t : 0;
            var done = prog.SectionDone.TryGetValue(id, out var d) ? d : 0;
            if (total == 0)
            {
                counter.Text = "选填";
                counter.Foreground = Ui.Brush("M3TextSecondaryBrush");
            }
            else
            {
                counter.Text = $"{done}/{total}";
                counter.Foreground = done == total ? Ui.Brush("M3SuccessBrush") : Ui.Brush("M3TextSecondaryBrush");
            }
        }
    }

    private void RefreshQuickActions()
    {
        if (_quickActionsHost is null || _record is null || _template is null) return;
        _quickActionsHost.Children.Clear();
        var completed = _record.Status == "completed";
        var wrap = new WrapPanel { HorizontalSpacing = 8, VerticalSpacing = 6 };
        wrap.Children.Add(Ui.ActionChip(completed ? "✓ 已完成 · 点击恢复草稿" : "标记为已完成", (_, _) =>
        {
            var next = completed ? "draft" : "completed";
            Store.Mutate(rec => rec.Status = next);
            AppLog.Action("record_status", $"record={LogRedactor.ShortId(_record?.Id)} status={next}");
            RefreshQuickActions();
            RefreshToc();
            ShowToast(next == "completed" ? "已标记为已完成" : "已恢复为草稿", InfoBarSeverity.Informational);
        }, completed ? Ico.Check : null));
        wrap.Children.Add(Ui.ActionChip("复制病历全文", (_, _) =>
        {
            Ui.CopyText(Store.ExportCurrentText());
            AppLog.Action("copy_record_text", $"record={LogRedactor.ShortId(_record?.Id)}");
            ShowToast("已复制病历全文到剪贴板");
        }, Ico.Copy));
        wrap.Children.Add(Ui.ActionChip("拍照识病历", async (_, _) => await StartOcrFlowAsync(), Ico.Document));
        var allCollapsed = _template.Sections.Count > 0 && _template.Sections.All(sec => _collapsedSections.Contains(sec.Id));
        wrap.Children.Add(Ui.ActionChip(allCollapsed ? "展开全部" : "收起全部", (_, _) =>
        {
            if (allCollapsed)
            {
                _collapsedSections.Clear();
                _collapsedFields.Clear();
            }
            else
            {
                foreach (var sec in _template.Sections)
                {
                    _collapsedSections.Add(sec.Id);
                    foreach (var f in sec.Fields) _collapsedFields.Add(f.Id);
                }
            }
            RebuildFormPreservingScroll();
        }, allCollapsed ? Ico.Down : Ico.Up));
        var hasKey = !string.IsNullOrWhiteSpace(Store.ApiKey);
        wrap.Children.Add(Ui.ActionChip(hasKey ? "AI 审核病历" : "AI 审核（需配置）", (_, _) =>
        {
            _aiVisible = true;
            ApplyAiVisibility();
            _ = RunAiAsync(AiPrompts.ModeReview);
        }, Ico.Sparkle));
        if (_aiReport is not null)
        {
            wrap.Children.Add(Ui.ActionChip("查看 AI 结果", (_, _) =>
            {
                _aiVisible = true;
                ApplyAiVisibility();
                _aiTab = 0;
                _aiShowLocal = false;
                RefreshAiPanel();
            }));
        }
        _quickActionsHost.Children.Add(wrap);

        var local = RecordEngine.LocalReport(_record, _template, Store.Catalog);
        var critical = local.Issues.Where(i => i.Severity == "critical").ToList();
        if (critical.Count > 0)
        {
            var content = new StackPanel { Spacing = 2 };
            var head = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
            head.Children.Add(Ui.Glyph(Ico.Warning, 14, Ui.Brush("M3ErrorBrush")));
            head.Children.Add(new TextBlock { Text = $"自动检查发现 {critical.Count} 项临床警示", FontSize = 13, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3ErrorBrush") });
            content.Children.Add(head);
            content.Children.Add(new TextBlock { Text = critical[0].Message, FontSize = 12, Foreground = Ui.Brush("M3OnSurfaceBrush"), TextWrapping = TextWrapping.Wrap, MaxLines = 2, TextTrimming = TextTrimming.CharacterEllipsis });
            var banner = new Button
            {
                Content = content,
                Background = Ui.Brush("M3ErrorContainerBrush"),
                Foreground = Ui.Brush("M3OnSurfaceBrush"),
                BorderThickness = new Thickness(0),
                CornerRadius = new CornerRadius(14),
                Padding = new Thickness(14, 10, 14, 10),
                HorizontalAlignment = HorizontalAlignment.Stretch,
                HorizontalContentAlignment = HorizontalAlignment.Stretch,
            };
            banner.Click += (_, _) =>
            {
                _aiVisible = true;
                ApplyAiVisibility();
                _aiTab = 0;
                _aiShowLocal = true;
                RefreshAiPanel();
            };
            _quickActionsHost.Children.Add(banner);
        }
    }

    private void RefreshToc()
    {
        if (_tocPanel is null || _record is null || _template is null) return;
        _tocPanel.Children.Clear();
        var prog = Progress();
        _tocPanel.Children.Add(new TextBlock { Text = "病历目录", FontSize = 12, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3TextSecondaryBrush"), Margin = new Thickness(8, 4, 0, 4) });
        _tocPanel.Children.Add(BuildTocItem("患者信息", prog.SectionDone.GetValueOrDefault("patient"), 3, () => ScrollToElement(_patientCard)));
        for (var i = 0; i < _template.Sections.Count; i++)
        {
            var section = _template.Sections[i];
            var captured = section;
            var done = prog.SectionDone.GetValueOrDefault(section.Id);
            var total = prog.SectionTotal.GetValueOrDefault(section.Id);
            _tocPanel.Children.Add(BuildTocItem($"{i + 1}. {section.Title}", done, total, () => JumpRailSection(captured.Id, smooth: true)));
        }
        _tocPanel.Children.Add(Ui.Divider());
    }

    private Button BuildTocItem(string title, int done, int total, Action onClick)
    {
        var grid = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
        var text = new TextBlock { Text = title, FontSize = 12.5, Foreground = Ui.Brush("M3OnSurfaceBrush"), TextTrimming = TextTrimming.CharacterEllipsis, MaxLines = 1 };
        grid.Children.Add(text);
        var count = new TextBlock
        {
            Text = total == 0 ? "选填" : $"{done}/{total}",
            FontSize = 11.5,
            FontWeight = FontWeights.SemiBold,
            Foreground = total > 0 && done == total ? Ui.Brush("M3SuccessBrush") : Ui.Brush("M3TextSecondaryBrush"),
            VerticalAlignment = VerticalAlignment.Center,
            Margin = new Thickness(6, 0, 0, 0),
        };
        Grid.SetColumn(count, 1);
        grid.Children.Add(count);
        var button = new Button
        {
            Content = grid,
            Background = new SolidColorBrush(Microsoft.UI.Colors.Transparent),
            BorderThickness = new Thickness(0),
            Padding = new Thickness(8, 6, 8, 6),
            CornerRadius = new CornerRadius(10),
            HorizontalAlignment = HorizontalAlignment.Stretch,
            HorizontalContentAlignment = HorizontalAlignment.Stretch,
            MinHeight = 0,
        };
        ToolTipService.SetToolTip(button, title);
        button.Click += (_, _) => onClick();
        return button;
    }

    private void RefreshCenterTabs()
    {
        if (_centerTabs is null || _record is null || _template is null) return;
        _centerTabs.Children.Clear();
        var prog = Progress();
        _centerTabs.Children.Add(Ui.ChipButton("病历内容", _centerTab == 0, (_, _) => SwitchCenterTab(0)));
        _centerTabs.Children.Add(Ui.ChipButton($"问诊清单 {prog.ChecklistDone}/{prog.ChecklistTotal}", _centerTab == 1, (_, _) => SwitchCenterTab(1)));
        _centerTabs.Children.Add(new TextBlock
        {
            Text = _centerTab == 0 ? "按科室模板逐项采集 · 必填项带 *" : "勾选仅用于自查，不进入病历正文 · 未确认的重点条目会在自动检查中提醒",
            FontSize = 11.5, Foreground = Ui.Brush("M3TextSecondaryBrush"), VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(6, 0, 0, 0),
            TextTrimming = TextTrimming.CharacterEllipsis, MaxLines = 1,
        });
        if (_formScroll is not null && _checklistScroll is not null)
        {
            _formScroll.Visibility = _centerTab == 0 ? Visibility.Visible : Visibility.Collapsed;
            _checklistScroll.Visibility = _centerTab == 1 ? Visibility.Visible : Visibility.Collapsed;
        }
        if (_railHost is not null) _railHost.Visibility = _centerTab == 0 ? Visibility.Visible : Visibility.Collapsed;
        if (_centerTab != 0)
        {
            _railSubSectionId = "";
            if (_railSubHost is not null) _railSubHost.Visibility = Visibility.Collapsed;
        }
        else
        {
            RefreshRailSub();
        }
    }

    private void SwitchCenterTab(int tab)
    {
        _centerTab = tab;
        RefreshCenterTabs();
        if (tab == 0) RefreshToc();
    }

    // =====================================================================
    // Checklist tab
    // =====================================================================

    private void BuildChecklistContent()
    {
        if (_checklistPanel is null || _record is null || _template is null) return;
        _checklistPanel.Children.Clear();
        _checklistPanel.Children.Add(Ui.SoftPanel(
            Ui.Body("问诊清单用于自查是否逐项询问（类似 Mini-CEX / OSCE 评分表）：勾选状态仅保存在本机，不进入病历正文；未确认的重点条目会在自动检查中提醒。", "M3Caption"),
            Ui.Brush("M3PrimaryContainerBrush"), 14, 16));

        var items = _template.Checklist.Where(i => RecordEngine.IsItemApplicable(i, _record.Patient)).ToList();
        foreach (var group in items.GroupBy(i => i.Group))
        {
            var groupItems = group.ToList();
            var done = groupItems.Count(i => _record.Checklist.TryGetValue(i.Id, out var c) && c);
            var stack = new StackPanel { Spacing = 6 };
            var head = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
            head.Children.Add(new TextBlock { Text = group.Key, FontSize = 14.5, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush") });
            var count = new TextBlock { Text = $"{done}/{groupItems.Count}", FontSize = 12, FontWeight = FontWeights.SemiBold, Foreground = done == groupItems.Count ? Ui.Brush("M3SuccessBrush") : Ui.Brush("M3TextSecondaryBrush") };
            Grid.SetColumn(count, 1);
            head.Children.Add(count);
            stack.Children.Add(head);
            stack.Children.Add(Ui.Progress(groupItems.Count == 0 ? 0 : (double)done / groupItems.Count, 4, done == groupItems.Count ? Ui.Brush("M3SuccessBrush") : Ui.Brush("M3PrimaryBrush")));

            foreach (var item in groupItems)
            {
                var captured = item;
                var content = new StackPanel { Spacing = 2 };
                content.Children.Add(new TextBlock { Text = item.Text, FontSize = 13.5, TextWrapping = TextWrapping.Wrap, Foreground = Ui.Brush("M3OnSurfaceBrush") });
                if (item.Priority == "high")
                    content.Children.Add(Ui.Chip("重点", Ui.Brush("M3TertiaryContainerBrush"), Ui.Brush("M3OnTertiaryContainerBrush")));
                var check = new CheckBox
                {
                    IsChecked = _record.Checklist.TryGetValue(item.Id, out var c) && c,
                    Content = content,
                    MinWidth = 0,
                    Margin = new Thickness(0, 2, 0, 2),
                };
                check.Click += (_, _) => SetChecklist(captured.Id, check.IsChecked == true);
                stack.Children.Add(check);
            }
            _checklistPanel.Children.Add(Ui.Card(stack, 14));
        }
    }

    private void SetChecklist(string itemId, bool isChecked)
    {
        Store.Mutate(rec =>
        {
            if (isChecked) rec.Checklist[itemId] = true;
            else rec.Checklist.Remove(itemId);
        });
        MarkAiStale();
        var offset = _checklistScroll.VerticalOffset;
        BuildChecklistContent();
        RefreshProgress();
        RefreshToc();
        RefreshCenterTabs();
        RefreshQuickActions();
        ScheduleAiRefresh();
        DispatcherQueue.TryEnqueue(() => _checklistScroll.ChangeView(null, offset, null, true));
    }

    // =====================================================================
    // Right-side section rail (level-1 nodes + level-2 sub-item panel)
    // =====================================================================

    private sealed class RailNode
    {
        public string Id = "";
        public string Label = "";
        public string Title = "";
        public bool HasSub;
    }

    private List<RailNode> CurrentRailNodes()
    {
        var nodes = new List<RailNode>();
        if (_template is null || _record is null) return nodes;
        nodes.Add(new RailNode { Id = "patient", Label = "患者", Title = "患者基本信息", HasSub = false });
        foreach (var section in _template.Sections)
        {
            var hasSub = section.Fields.Any(f => f.Type != "computed" && !(f.AppliesTo == "female" && _record.Patient.Gender != "female"));
            var label = section.Title.Length > 4 ? section.Title[..4] : section.Title;
            if (hasSub) label += "‹";
            nodes.Add(new RailNode
            {
                Id = section.Id,
                Label = label,
                Title = section.Title + (hasSub ? "（按住向左滑或长按展开小项）" : ""),
                HasSub = hasSub,
            });
        }
        return nodes;
    }

    private void RefreshRail()
    {
        if (_railHost is null || _railEntriesHost is null || _record is null || _template is null) return;
        _railEntriesHost.Children.Clear();
        foreach (var node in CurrentRailNodes())
        {
            var text = new TextBlock
            {
                Text = node.Label, FontSize = 9.5, FontWeight = FontWeights.Normal,
                Foreground = Ui.Brush("M3TextSecondaryBrush"),
                HorizontalAlignment = HorizontalAlignment.Center,
                VerticalAlignment = VerticalAlignment.Center,
                TextAlignment = TextAlignment.Center,
                TextTrimming = TextTrimming.CharacterEllipsis,
                MaxLines = 1,
            };
            var border = new Border
            {
                CornerRadius = new CornerRadius(8),
                Background = new SolidColorBrush(Microsoft.UI.Colors.Transparent),
                Tag = node.Id,
                Child = text,
                IsHitTestVisible = false,
                HorizontalAlignment = HorizontalAlignment.Stretch,
            };
            _railEntriesHost.Children.Add(border);
        }
        _railActiveId = "";
        LayoutRailNodes();
        // Rebuilding the form invalidates child bounds until the next layout pass, so
        // defer active-section detection instead of computing from stale positions.
        ScheduleRailActiveUpdate();
    }

    private void ScheduleRailActiveUpdate()
    {
        _railActiveTimer?.Stop();
        _railActiveTimer = DispatcherQueue.CreateTimer();
        _railActiveTimer.Interval = TimeSpan.FromMilliseconds(120);
        _railActiveTimer.IsRepeating = false;
        _railActiveTimer.Tick += (sender, _) => { sender.Stop(); UpdateRailActive(); };
        _railActiveTimer.Start();
    }

    private void LayoutRailNodes()
    {
        if (_railHost is null || _railEntriesHost is null) return;
        var count = _railEntriesHost.Children.Count;
        if (count == 0) return;
        var available = Math.Max(60, _railHost.ActualHeight - 12);
        var each = Math.Max(20, available / count);
        foreach (var child in _railEntriesHost.Children)
        {
            if (child is FrameworkElement element) element.Height = each;
        }
    }

    private double? TryTop(FrameworkElement element)
    {
        try
        {
            if (_formPanel is null) return null;
            return element.TransformToVisual(_formPanel).TransformPoint(new Windows.Foundation.Point(0, 0)).Y;
        }
        catch { return null; }
    }

    private void UpdateRailActive()
    {
        if (_record is null || _template is null || _formScroll is null || _formPanel is null || _centerTab != 0 || _railEntriesHost is null) return;
        var positions = new List<(string Id, double Y)>();
        foreach (var section in _template.Sections)
        {
            if (_sectionCards.TryGetValue(section.Id, out var card) && TryTop(card) is double y)
                positions.Add((section.Id, y));
        }
        if (positions.Count == 0) return;
        // Before the first layout pass after a rebuild every child reports Y=0; ignore that
        // transient state so the highlighted node doesn't jump to the last section.
        if (positions.All(p => p.Y <= 0.5) && _formScroll.VerticalOffset > 0.5) return;
        var threshold = _formScroll.VerticalOffset + 72;
        var active = "patient";
        foreach (var (id, y) in positions)
        {
            if (y <= threshold) active = id;
        }
        if (active != _railActiveId) HighlightRail(active);
    }

    private void HighlightRail(string activeId)
    {
        _railActiveId = activeId;
        if (_railEntriesHost is null) return;
        foreach (var child in _railEntriesHost.Children)
        {
            if (child is not Border border) continue;
            var isActive = (border.Tag as string) == activeId;
            border.Background = isActive ? Ui.Brush("M3PrimaryContainerBrush") : new SolidColorBrush(Microsoft.UI.Colors.Transparent);
            if (border.Child is TextBlock tb)
            {
                tb.Foreground = isActive ? Ui.Brush("M3OnPrimaryContainerBrush") : Ui.Brush("M3TextSecondaryBrush");
                tb.FontWeight = isActive ? FontWeights.SemiBold : FontWeights.Normal;
            }
        }
    }

    private string RailIdAtY(double y)
    {
        var nodes = CurrentRailNodes();
        if (nodes.Count == 0) return "";
        var h = _railEntriesHost?.ActualHeight ?? 0;
        if (h <= 1) return nodes[0].Id;
        var idx = (int)(y / h * nodes.Count);
        idx = Math.Clamp(idx, 0, nodes.Count - 1);
        return nodes[idx].Id;
    }

    private void JumpRailSection(string id, bool smooth)
    {
        if (_record is null || _template is null || string.IsNullOrEmpty(id)) return;
        if (_centerTab != 0)
        {
            _centerTab = 0;
            RefreshCenterTabs();
            RefreshToc();
        }
        _railSubSectionId = "";
        RefreshRailSub();
        var layoutChanged = false;
        if (id == "patient")
        {
            if (!_patientExpanded)
            {
                _patientExpanded = true;
                layoutChanged = true;
            }
        }
        else
        {
            layoutChanged = _collapsedSections.Remove(id);
        }
        if (layoutChanged) RebuildFormPreservingScroll();
        var target = id == "patient" ? (FrameworkElement?)_patientCard : _sectionCards.GetValueOrDefault(id);
        if (target is null) return;
        void DoScroll()
        {
            if (smooth)
            {
                ScrollToElement(target);
            }
            else
            {
                try
                {
                    target.StartBringIntoView(new BringIntoViewOptions { AnimationDesired = false, VerticalAlignmentRatio = 0.06 });
                }
                catch { }
                UpdateRailActive();
            }
        }
        if (layoutChanged) DispatcherQueue.TryEnqueue(DoScroll);
        else DoScroll();
    }

    private void JumpRailField(string sectionId, string fieldId)
    {
        if (_record is null || _template is null) return;
        _railSubSectionId = "";
        RefreshRailSub();
        if (_centerTab != 0)
        {
            _centerTab = 0;
            RefreshCenterTabs();
            RefreshToc();
        }
        var layoutChanged = _collapsedSections.Remove(sectionId);
        layoutChanged |= _collapsedFields.Remove(fieldId);
        if (layoutChanged) RebuildFormPreservingScroll();
        FrameworkElement? target = _fieldAnchors.GetValueOrDefault(fieldId) ?? _sectionCards.GetValueOrDefault(sectionId);
        if (target is null) return;
        DispatcherQueue.TryEnqueue(() =>
        {
            ScrollToElement(target);
            UpdateRailActive();
        });
    }

    private void OpenRailSub(string id)
    {
        if (_record is null || _template is null) return;
        var node = CurrentRailNodes().FirstOrDefault(n => n.Id == id);
        if (node is null || !node.HasSub) return;
        _railSubSectionId = id;
        RefreshRailSub();
    }

    private void RefreshRailSub()
    {
        if (_railSubHost is null) return;
        if (_railSubSectionId.Length == 0 || _template is null || _record is null || _centerTab != 0)
        {
            _railSubHost.Visibility = Visibility.Collapsed;
            _railSubHost.Child = null;
            return;
        }
        var section = _template.Sections.FirstOrDefault(sec => sec.Id == _railSubSectionId);
        if (section is null)
        {
            _railSubSectionId = "";
            _railSubHost.Visibility = Visibility.Collapsed;
            _railSubHost.Child = null;
            return;
        }
        var fields = section.Fields.Where(f => f.Type != "computed" && !(f.AppliesTo == "female" && _record.Patient.Gender != "female")).ToList();
        var stack = new StackPanel { Spacing = 6 };
        var header = Ui.Columns((1, GridUnitType.Star), (0, GridUnitType.Auto));
        var title = new TextBlock
        {
            Text = section.Title, FontSize = 14, FontWeight = FontWeights.SemiBold,
            Foreground = Ui.Brush("M3OnSurfaceBrush"), VerticalAlignment = VerticalAlignment.Center,
            TextTrimming = TextTrimming.CharacterEllipsis, MaxLines = 1,
        };
        header.Children.Add(title);
        var close = Ui.IconButton(Ico.Close, "关闭小项面板", (_, _) =>
        {
            _railSubSectionId = "";
            RefreshRailSub();
        });
        close.Width = 30;
        close.Height = 30;
        close.Padding = new Thickness(0);
        close.MinHeight = 0;
        close.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(close, 1);
        header.Children.Add(close);
        stack.Children.Add(header);
        stack.Children.Add(Ui.Caption($"本节小项 · {fields.Count} 项 · 点击跳转"));
        stack.Children.Add(Ui.Divider());
        if (fields.Count == 0)
        {
            stack.Children.Add(Ui.Caption("本节没有可填写分项"));
        }
        else
        {
            var list = new StackPanel { Spacing = 2 };
            foreach (var field in fields)
            {
                var captured = field;
                var row = new Grid { ColumnSpacing = 6 };
                row.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
                row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
                var textStack = new StackPanel { Spacing = 0 };
                textStack.Children.Add(new TextBlock
                {
                    Text = field.Label, FontSize = 12.5, Foreground = Ui.Brush("M3OnSurfaceBrush"),
                    TextTrimming = TextTrimming.CharacterEllipsis, MaxLines = 1,
                });
                var v = RecordEngine.ValueOf(_record.Values, field.Id);
                if (v.Length > 0)
                {
                    textStack.Children.Add(new TextBlock
                    {
                        Text = ValuePreview(v), FontSize = 11, Foreground = Ui.Brush("M3TextSecondaryBrush"),
                        TextTrimming = TextTrimming.CharacterEllipsis, MaxLines = 1,
                    });
                }
                row.Children.Add(textStack);
                if (v.Length > 0)
                {
                    var check = Ui.Glyph(Ico.Check, 12, Ui.Brush("M3SuccessBrush"));
                    check.VerticalAlignment = VerticalAlignment.Center;
                    Grid.SetColumn(check, 1);
                    row.Children.Add(check);
                }
                var button = new Button
                {
                    Content = row,
                    Background = new SolidColorBrush(Microsoft.UI.Colors.Transparent),
                    BorderThickness = new Thickness(0),
                    Padding = new Thickness(8, 6, 8, 6),
                    MinHeight = 0,
                    MinWidth = 0,
                    CornerRadius = new CornerRadius(10),
                    HorizontalAlignment = HorizontalAlignment.Stretch,
                    HorizontalContentAlignment = HorizontalAlignment.Stretch,
                };
                ToolTipService.SetToolTip(button, field.Label);
                button.Click += (_, _) => JumpRailField(section.Id, captured.Id);
                list.Children.Add(button);
            }
            stack.Children.Add(new ScrollViewer
            {
                Content = list,
                VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
                HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
                MaxHeight = 500,
            });
        }
        _railSubHost.Child = stack;
        _railSubHost.Visibility = Visibility.Visible;
    }

    private void StartRailHoldTimer()
    {
        _railHoldTimer?.Stop();
        _railHoldTimer = DispatcherQueue.CreateTimer();
        _railHoldTimer.Interval = TimeSpan.FromMilliseconds(450);
        _railHoldTimer.IsRepeating = false;
        _railHoldTimer.Tick += RailHoldTimer_Tick;
        _railHoldTimer.Start();
    }

    private void RailHoldTimer_Tick(DispatcherQueueTimer sender, object args)
    {
        sender.Stop();
        if (_railSubOpened || _railPointerId == 0) return;
        var node = CurrentRailNodes().FirstOrDefault(n => n.Id == _railPressedId);
        if (node is { HasSub: true })
        {
            _railSubOpened = true;
            OpenRailSub(node.Id);
        }
    }

    private FrameworkElement? RailPointerSurface => (FrameworkElement?)_railEntriesHost ?? _railHost;

    private void RailHost_PointerPressed(object sender, PointerRoutedEventArgs e)
    {
        if (_railHost is null || _railEntriesHost is null) return;
        var surface = RailPointerSurface;
        if (surface is null) return;
        var pt = e.GetCurrentPoint(surface);
        if (!pt.Properties.IsLeftButtonPressed) return;
        var id = RailIdAtY(pt.Position.Y);
        if (id.Length == 0) return;
        _railPointerId = e.Pointer.PointerId;
        _railDownPoint = pt.Position;
        _railPressedId = id;
        _railLastScrubbedId = id;
        _railSubOpened = false;
        _railHost.CapturePointer(e.Pointer);
        e.Handled = true;
        JumpRailSection(id, smooth: true);
        StartRailHoldTimer();
    }

    private void RailHost_PointerMoved(object sender, PointerRoutedEventArgs e)
    {
        if (_railHost is null || _railEntriesHost is null || e.Pointer.PointerId != _railPointerId) return;
        var surface = RailPointerSurface;
        if (surface is null) return;
        var pt = e.GetCurrentPoint(surface);
        var dx = _railDownPoint.X - pt.Position.X;
        var dy = pt.Position.Y - _railDownPoint.Y;
        e.Handled = true;
        if (_railSubOpened) return;
        var node = CurrentRailNodes().FirstOrDefault(n => n.Id == _railPressedId);
        if (node is { HasSub: true } && dx > 18)
        {
            _railSubOpened = true;
            _railHoldTimer?.Stop();
            OpenRailSub(node.Id);
            return;
        }
        if (Math.Abs(dy) > 8)
        {
            var id = RailIdAtY(pt.Position.Y);
            if (id.Length > 0 && id != _railLastScrubbedId)
            {
                _railLastScrubbedId = id;
                _railPressedId = id;
                JumpRailSection(id, smooth: false);
                StartRailHoldTimer();
            }
        }
    }

    private void RailHost_PointerReleased(object sender, PointerRoutedEventArgs e)
    {
        if (e.Pointer.PointerId != _railPointerId) return;
        _railHoldTimer?.Stop();
        _railPointerId = 0;
        _railPressedId = "";
        _railLastScrubbedId = "";
        try { _railHost?.ReleasePointerCapture(e.Pointer); } catch { }
        e.Handled = true;
    }

    private void RailHost_PointerCaptureLost(object sender, PointerRoutedEventArgs e)
    {
        if (e.Pointer.PointerId == _railPointerId)
        {
            _railHoldTimer?.Stop();
            _railPointerId = 0;
            _railPressedId = "";
            _railLastScrubbedId = "";
        }
    }

    // =====================================================================
    // Scrolling, export, toast
    // =====================================================================

    private void ScrollToElement(FrameworkElement? element)
    {
        if (element is null) return;
        if (_centerTab != 0)
        {
            _centerTab = 0;
            RefreshCenterTabs();
            RefreshToc();
        }
        element.StartBringIntoView(new BringIntoViewOptions { AnimationDesired = true, VerticalAlignmentRatio = 0.08 });
    }

    private async Task ShowExportDialogAsync()
    {
        var dialog = new ContentDialog
        {
            XamlRoot = RootGrid.XamlRoot,
            Title = "导出与复制",
            CloseButtonText = "关闭",
        };
        var stack = new StackPanel { Spacing = 8, MinWidth = 500 };
        stack.Children.Add(Ui.Caption($"当前病历：{_record!.Patient.Name.Trim().IfBlank("未命名患者")} · {_template!.Name}"));
        var pdfBtn = Ui.PrimaryButton("导出标准病历 PDF（A4 多页，推荐）", null, Ico.Document);
        pdfBtn.HorizontalAlignment = HorizontalAlignment.Stretch;
        pdfBtn.Click += (_, _) =>
        {
            dialog.Hide();
            _ = ExportStandardDocumentAsync(pdf: true);
        };
        stack.Children.Add(pdfBtn);
        var pngBtn = Ui.SecondaryButton("导出标准病历图片（PNG 长图）", null, Ico.Document);
        pngBtn.HorizontalAlignment = HorizontalAlignment.Stretch;
        pngBtn.Click += (_, _) =>
        {
            dialog.Hide();
            _ = ExportStandardDocumentAsync(pdf: false);
        };
        stack.Children.Add(pngBtn);
        stack.Children.Add(Ui.Caption("标准病历版式：A4 纸张、宋体「入院记录」、双横线标题、基本信息两栏表；其后单栏：主诉/现病史等为「标题：内容」行内加粗格式，体格检查/专科情况/辅助检查居中，「体格检查」生命体征分栏表格，初步诊断与医师签名整体靠右；PDF 与 PNG 均按 300 DPI 输出，可直接打印或提交。"));
        stack.Children.Add(Ui.Divider());
        var copyBtn = Ui.SecondaryButton("复制病历全文（纯文本）", null, Ico.Copy);
        copyBtn.HorizontalAlignment = HorizontalAlignment.Stretch;
        copyBtn.Click += (_, _) =>
        {
            Ui.CopyText(Store.ExportCurrentText());
            AppLog.Action("copy_record_text", $"record={LogRedactor.ShortId(_record?.Id)}");
            dialog.Hide();
            ShowToast("已复制病历全文到剪贴板");
        };
        stack.Children.Add(copyBtn);
        var recordBtn = Ui.SecondaryButton("导出结构化病历（.json，可导入 Android 端）", null, Ico.Export);
        recordBtn.HorizontalAlignment = HorizontalAlignment.Stretch;
        recordBtn.Click += (_, _) =>
        {
            dialog.Hide();
            _ = ExportRecordFileAsync();
        };
        stack.Children.Add(recordBtn);
        var backupBtn = Ui.SecondaryButton("导出全部病历备份（.json）", null, Ico.Save);
        backupBtn.HorizontalAlignment = HorizontalAlignment.Stretch;
        backupBtn.Click += (_, _) =>
        {
            dialog.Hide();
            _ = ExportBackupFileAsync();
        };
        stack.Children.Add(backupBtn);
        stack.Children.Add(Ui.Caption("JSON 文件保留全部结构化字段、引导式采集内容和问诊清单勾选状态，可在 Android 与 Windows 端互相导入；纯文本适合直接粘贴到教学作业或文档。"));
        dialog.Content = stack;
        await dialog.ShowAsync();
    }

    private async Task ExportStandardDocumentAsync(bool pdf)
    {
        await Task.Delay(200);
        try
        {
            if (_record is null || _template is null) return;
            var format = pdf ? "pdf" : "png300";
            var started = Environment.TickCount64;
            AppLog.Action("export_standard_start", $"format={format} record={LogRedactor.ShortId(_record.Id)} template={_template.Id}");
            var doc = MedicalDocument.Build(_record, _template, Store.Catalog);
            var who = Ui.SafeFileName(_record.Patient.Name.Trim().IfBlank("未命名"));
            var tpl = Ui.SafeFileName(_template.ShortName.IfBlank(_template.Id));
            var stamp = RecordEngine.StampForFile();
            string saved;
            if (pdf)
            {
                var bytes = await Task.Run(() => MedicalDocumentRenderer.RenderPdf(doc));
                saved = await Ui.PickSaveBytesAsync($"易病历-{who}-{tpl}-{stamp}.pdf", "PDF 文档", ".pdf", bytes) ?? "";
                AppLog.Info("Export", $"standard success format=pdf pages={MedicalDocumentRenderer.CountPages(doc)} bytes={bytes.Length} costMs={Environment.TickCount64 - started}");
                if (saved.Length > 0) ShowToast($"标准病历 PDF 已导出：{saved}（{MedicalDocumentRenderer.CountPages(doc)} 页，300 DPI 高清）");
            }
            else
            {
                var bytes = await Task.Run(() => MedicalDocumentRenderer.RenderPng(doc));
                saved = await Ui.PickSaveBytesAsync($"易病历-{who}-{tpl}-{stamp}.png", "PNG 图片", ".png", bytes) ?? "";
                AppLog.Info("Export", $"standard success format=png300 pages={MedicalDocumentRenderer.CountPages(doc)} bytes={bytes.Length} costMs={Environment.TickCount64 - started}");
                if (saved.Length > 0) ShowToast($"标准病历图片已导出：{saved}（共 {MedicalDocumentRenderer.CountPages(doc)} 页，300 DPI 长图）");
            }
        }
        catch (Exception e)
        {
            AppLog.Error("Export", $"standard failed format={(pdf ? "pdf" : "png300")}", e);
            ShowToast("导出失败：" + e.Message, InfoBarSeverity.Error);
        }
    }

    private async Task ExportRecordFileAsync()
    {
        await Task.Delay(200);
        try
        {
            var who = Ui.SafeFileName(_record!.Patient.Name.Trim().IfBlank("未命名"));
            var tpl = Ui.SafeFileName(_template!.ShortName.IfBlank(_template.Id));
            var name = $"易病历-{who}-{tpl}-{RecordEngine.StampForFile()}.json";
            AppLog.Action("export_record_json_ui", $"record={LogRedactor.ShortId(_record.Id)}");
            var saved = await Ui.PickSaveTextAsync(name, Store.ExportCurrentJson());
            AppLog.Info("Export", $"record json saved={saved is not null}");
            if (saved is not null) ShowToast($"病历文件已导出：{saved}");
        }
        catch (Exception e)
        {
            AppLog.Error("Export", "record json failed", e);
            ShowToast("导出失败：" + e.Message, InfoBarSeverity.Error);
        }
    }

    private async Task ExportBackupFileAsync()
    {
        await Task.Delay(200);
        try
        {
            var name = $"easycase-backup-{RecordEngine.StampForFile()}.json";
            AppLog.Action("export_backup_ui", $"records={Store.Records.Count}");
            var saved = await Ui.PickSaveTextAsync(name, Store.ExportBackupJson());
            AppLog.Info("Export", $"backup saved={saved is not null} records={Store.Records.Count}");
            if (saved is not null) ShowToast($"备份已导出：{saved}（{Store.Records.Count} 份病历）");
        }
        catch (Exception e)
        {
            AppLog.Error("Export", "backup failed", e);
            ShowToast("导出失败：" + e.Message, InfoBarSeverity.Error);
        }
    }

    private void ShowToast(string message, InfoBarSeverity severity = InfoBarSeverity.Success)
    {
        if (_toast is null) return;
        _toast.Severity = severity;
        _toast.Title = severity switch { InfoBarSeverity.Error => "操作失败", InfoBarSeverity.Warning => "提示", InfoBarSeverity.Informational => "提示", _ => "完成" };
        _toast.Message = message;
        _toast.IsOpen = true;
        _toastTimer ??= Microsoft.UI.Dispatching.DispatcherQueue.GetForCurrentThread().CreateTimer();
        _toastTimer.Interval = TimeSpan.FromSeconds(5);
        _toastTimer.IsRepeating = false;
        _toastTimer.Tick -= ToastTimer_Tick;
        _toastTimer.Tick += ToastTimer_Tick;
        _toastTimer.Stop();
        _toastTimer.Start();
    }

    private void ToastTimer_Tick(DispatcherQueueTimer sender, object args)
    {
        sender.Stop();
        if (_toast is not null) _toast.IsOpen = false;
    }
}

internal static class StringUiExtensions
{
    public static string IfBlank(this string? value, string fallback) => string.IsNullOrWhiteSpace(value) ? fallback : value.Trim();
}
