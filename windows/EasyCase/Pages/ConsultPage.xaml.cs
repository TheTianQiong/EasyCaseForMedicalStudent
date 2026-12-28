using EasyCase.Core;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;

namespace EasyCase.Pages;

/// <summary>
/// Dedicated AI guided HPI consultation page: one single non-repeated HPI question per turn,
/// with a live editable HPI draft on the right that AI updates after every answer.
/// </summary>
public sealed partial class ConsultPage : Page
{
    private AppStore Store => App.Store;
    private CaseRecord? _record;
    private Template? _template;
    private ConsultStep? _step;
    private bool _busy;
    private string _error = "";
    private string _selectedLabel = "";
    private string _answer = "";
    private bool _showHistory;
    private TextBox? _answerBox;
    private TextBox? _draftBox;
    private bool _suppressDraft;
    private Button? _applyBtn;
    private Button? _restartBtn;
    private StackPanel _questionHost = null!;
    private ScrollViewer _questionScroll = null!;
    private string _draft = "";

    public ConsultPage()
    {
        InitializeComponent();
        Loaded += (_, _) => BuildPage();
    }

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

        _draft = RecordEngine.ValueOf(_record.Values, ConsultLog.DraftKey);
        RootGrid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        RootGrid.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });

        // ---------------- Top bar ----------------
        var top = new Grid { Margin = new Thickness(24, 10, 24, 10), ColumnSpacing = 12 };
        top.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        top.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        top.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        var back = Ui.SecondaryButton("返回病历", (_, _) => App.MainWindow?.BackToEditor(), Ico.Back);
        back.VerticalAlignment = VerticalAlignment.Center;
        top.Children.Add(back);
        var titles = new StackPanel { Spacing = 1, VerticalAlignment = VerticalAlignment.Center };
        titles.Children.Add(Ui.Txt("AI 引导式问诊", "M3PageTitle"));
        var chief = RecordEngine.ValueOf(_record.Values, "chief.complaint").Trim();
        titles.Children.Add(Ui.Caption(
            $"{_record.Patient.Name.Trim().IfBlank("未命名患者")} · {_template.Name} · 主诉：{(chief.Length > 0 ? chief : "（未填写）")} · 一次只问一个现病史问题"));
        Grid.SetColumn(titles, 1);
        top.Children.Add(titles);
        _restartBtn = Ui.SecondaryButton("重新问诊", async (_, _) => await RestartAsync(), Ico.Refresh);
        _restartBtn.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(_restartBtn, 2);
        top.Children.Add(_restartBtn);
        Grid.SetRow(top, 0);
        RootGrid.Children.Add(top);

        // ---------------- Body: left question, right live draft ----------------
        var body = new Grid { Margin = new Thickness(24, 0, 24, 18), ColumnSpacing = 14 };
        body.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1.15, GridUnitType.Star) });
        body.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(0.85, GridUnitType.Star) });
        Grid.SetRow(body, 1);
        RootGrid.Children.Add(body);

        _questionHost = new StackPanel { Spacing = 10 };
        _questionScroll = new ScrollViewer
        {
            Content = _questionHost,
            VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
            HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
        };
        var questionCard = new Border
        {
            Background = Ui.Brush("M3CardBrush"),
            BorderBrush = Ui.Brush("M3OutlineSoftBrush"),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(20),
            Padding = new Thickness(18, 16, 18, 16),
            Child = _questionScroll,
        };
        Grid.SetColumn(questionCard, 0);
        body.Children.Add(questionCard);

        var draftCard = new Border
        {
            Background = Ui.Brush("M3CardBrush"),
            BorderBrush = Ui.Brush("M3OutlineSoftBrush"),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(20),
            Padding = new Thickness(18, 16, 18, 16),
            Child = BuildDraftPanel(),
        };
        Grid.SetColumn(draftCard, 1);
        body.Children.Add(draftCard);

        RefreshQuestion();
        _ = ConsultStartAsync();
    }

    private FrameworkElement BuildDraftPanel()
    {
        var grid = new Grid { RowSpacing = 8 };
        grid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        grid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        grid.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
        grid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });

        var head = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        head.Children.Add(new TextBlock { Text = "现病史草稿", FontSize = 16, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush"), VerticalAlignment = VerticalAlignment.Center });
        head.Children.Add(Ui.Chip("实时更新 · 可修改", Ui.Brush("M3TertiaryContainerBrush"), Ui.Brush("M3OnTertiaryContainerBrush")));
        grid.Children.Add(head);

        var caption = Ui.Caption("AI 每得到一个回答都会把内容整理进草稿；你可以直接在下方修改，后续提问会基于你的草稿继续完善。");
        caption.Margin = new Thickness(0, 2, 0, 2);
        Grid.SetRow(caption, 1);
        grid.Children.Add(caption);

        _draftBox = new TextBox
        {
            AcceptsReturn = true,
            TextWrapping = TextWrapping.Wrap,
            IsSpellCheckEnabled = false,
            FontSize = 14,
            PlaceholderText = "主诉与现病史信息会随着问答逐步出现在这里，也可以手动输入…",
            Text = _draft,
            MinHeight = 160,
            Padding = new Thickness(10, 8, 10, 8),
            CornerRadius = new CornerRadius(10),
        };
        ScrollViewer.SetVerticalScrollBarVisibility(_draftBox, ScrollBarVisibility.Auto);
        ScrollViewer.SetHorizontalScrollBarVisibility(_draftBox, ScrollBarVisibility.Disabled);
        _draftBox.TextChanged += (_, _) =>
        {
            if (_suppressDraft) return;
            _draft = _draftBox?.Text ?? "";
            if (_record is not null)
            {
                var id = _record.Id;
                Store.Mutate(rec =>
                {
                    if (rec.Id == id) rec.Values[ConsultLog.DraftKey] = _draft;
                });
            }
            UpdateApplyEnabled();
        };
        Grid.SetRow(_draftBox, 2);
        grid.Children.Add(_draftBox);

        var actions = new StackPanel { Spacing = 6 };
        var btnRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        _applyBtn = Ui.PrimaryButton("写入现病史并返回病历", async (_, _) => await ApplyDraftAsync(), Ico.Save);
        _applyBtn.IsEnabled = _draft.Trim().Length > 0;
        btnRow.Children.Add(_applyBtn);
        actions.Children.Add(btnRow);
        actions.Children.Add(Ui.Caption("写入后返回病历编辑页，可继续核对修改或补充既往史、个人史等章节；草稿同时保存在本机病历中。"));
        Grid.SetRow(actions, 3);
        grid.Children.Add(actions);

        return grid;
    }

    private string CurrentDraft() => _draftBox?.Text ?? _draft;

    private void SetDraft(string text)
    {
        _draft = text ?? "";
        if (_draftBox is not null)
        {
            _suppressDraft = true;
            _draftBox.Text = _draft;
            _suppressDraft = false;
        }
        UpdateApplyEnabled();
    }

    private void UpdateApplyEnabled()
    {
        if (_applyBtn is not null) _applyBtn.IsEnabled = CurrentDraft().Trim().Length > 0 && !_busy;
        if (_restartBtn is not null)
        {
            var chief = _record is null ? "" : RecordEngine.ValueOf(_record.Values, "chief.complaint").Trim();
            _restartBtn.IsEnabled = !_busy && !string.IsNullOrWhiteSpace(Store.ApiKey) && chief.Length > 0;
        }
    }

    private void PersistDraft()
    {
        if (_record is null) return;
        var id = _record.Id;
        var draft = CurrentDraft();
        _draft = draft;
        Store.Mutate(rec =>
        {
            if (rec.Id == id) rec.Values[ConsultLog.DraftKey] = draft;
        });
    }

    private async Task ConsultStartAsync()
    {
        if (_record is null || _template is null || _busy) return;
        if (string.IsNullOrWhiteSpace(Store.ApiKey))
        {
            _error = "尚未配置 AI 服务 API Key。请到「设置 → AI 助手」配置后再使用智能问诊；未配置时仍可使用「引导式采集」。";
            RefreshQuestion();
            return;
        }
        if (string.IsNullOrWhiteSpace(RecordEngine.ValueOf(_record.Values, "chief.complaint")))
        {
            _error = "请先返回病历填写「主诉」，再开始 AI 智能问诊。";
            RefreshQuestion();
            return;
        }
        _error = "";
        var log = ConsultLog.Parse(RecordEngine.ValueOf(_record.Values, ConsultLog.Key));
        AppLog.Action("consult_start", $"record={LogRedactor.ShortId(_record.Id)} existingLog={log.Count} draftLen={CurrentDraft().Length}");
        await RequestNextAsync(log);
    }

    private async Task RequestNextAsync(List<ConsultEntry> log)
    {
        if (_record is null || _template is null || _busy) return;
        var draftAtRequest = CurrentDraft();
        AppLog.Info("Consult", $"request_next record={LogRedactor.ShortId(_record.Id)} asked={log.Count} draftLen={draftAtRequest.Length}");
        var messages = AiPrompts.ConsultMessages(_template, _record, Store.Catalog, log, draftAtRequest);
        var recordId = _record.Id;
        _busy = true;
        _error = "";
        _step = null;
        _answerBox = null;
        RefreshQuestion();
        UpdateApplyEnabled();
        async Task<string> ConsultChatAsync(List<ChatTurn> msgs)
        {
            var callStarted = Environment.TickCount64;
            var inputChars = msgs.Sum(m => (m.Content ?? "").Length);
            try
            {
                var result = await AiClient.ChatAsync(Store.Settings, Store.ApiKey, msgs);
                Store.RecordAiUsage(AiUsage.ModeConsult, _template?.Name ?? "", inputChars, result.Length, true, Environment.TickCount64 - callStarted);
                return result;
            }
            catch
            {
                Store.RecordAiUsage(AiUsage.ModeConsult, _template?.Name ?? "", inputChars, 0, false, Environment.TickCount64 - callStarted);
                throw;
            }
        }
        try
        {
            var asked = log.Select(e => e.Question).ToList();
            var content = await ConsultChatAsync(messages);
            var step = AiParser.ParseConsult(content);
            if (!step.Finished && ConsultRules.NeedsRetry(step.Question, asked))
            {
                // 模型重复提问或一次问了多个问题时，自动要求重试一次（仅一问、且不重复）。
                var retryMessages = AiPrompts.ConsultMessages(
                    _template, _record, Store.Catalog, log, draftAtRequest,
                    "上一轮问题与已问过的问题重复，或一次包含了多个问题。请只提出一个尚未问过、仅针对现病史的单一问题，并更新现病史草稿；如果现病史要素已基本覆盖，请直接 finished=true，不要继续重复提问。");
                content = await ConsultChatAsync(retryMessages);
                step = AiParser.ParseConsult(content);
            }
            if (!step.Finished)
            {
                var stillBad = ConsultRules.NeedsRetry(step.Question, asked);
                var draftForStep = string.IsNullOrWhiteSpace(step.Draft) ? draftAtRequest : step.Draft.Trim();
                var fallback = stillBad ? ConsultRules.NextFallbackQuestion(asked) : null;
                if (log.Count >= ConsultRules.MaxQuestions ||
                    (stillBad && (log.Count >= ConsultRules.MinForceFinishAfter || fallback is null)))
                {
                    // 模型持续重复/多问或已达到最大问题数：自动结束，避免无限重复。
                    step = new ConsultStep
                    {
                        Stage = "问诊小结",
                        Question = "已完成现病史主要要素采集。",
                        Options = new List<ConsultOption>(),
                        Finished = true,
                        Summary = ConsultRules.AutoFinishedSummary(log.Count),
                        Draft = draftForStep,
                    };
                }
                else if (fallback is not null)
                {
                    // 模型仍重复时，由本地按未覆盖的现病史维度给出下一个确定的问题，保证继续推进。
                    step = new ConsultStep
                    {
                        Stage = fallback.Stage,
                        Question = fallback.Question,
                        Options = fallback.Options,
                        Finished = false,
                        Summary = "",
                        Draft = draftForStep,
                    };
                }
            }
            if (_record?.Id != recordId) return;
            AppLog.Info("Consult", $"next success asked={log.Count} finished={step.Finished} stage={step.Stage} questionLen={step.Question.Length} options={step.Options.Count} draftLen={(step.Draft ?? "").Length}");
            _step = step;
            _selectedLabel = "";
            _answer = "";
            var aiDraft = (step.Draft ?? "").Trim();
            if (aiDraft.Length > 0 && CurrentDraft() == draftAtRequest)
            {
                SetDraft(aiDraft);
                PersistDraft();
            }
            else if (CurrentDraft() != draftAtRequest)
            {
                // 用户在请求期间手动修改了草稿：保留用户修改，不覆盖。
                PersistDraft();
            }
        }
        catch (Exception e)
        {
            AppLog.Error("Consult", $"next failed asked={log.Count}", e);
            if (_record?.Id == recordId) _error = string.IsNullOrWhiteSpace(e.Message) ? "AI 请求失败，请稍后重试。" : e.Message;
        }
        finally
        {
            _busy = false;
            if (_record?.Id == recordId)
            {
                _answerBox = null;
                RefreshQuestion();
                UpdateApplyEnabled();
            }
        }
    }

    private async Task RetryAsync()
    {
        if (_busy || _record is null) return;
        if (_step is { Finished: true }) return;
        AppLog.Action("consult_retry", $"record={LogRedactor.ShortId(_record.Id)}");
        var log = ConsultLog.Parse(RecordEngine.ValueOf(_record.Values, ConsultLog.Key));
        if (log.Count == 0) await ConsultStartAsync();
        else await RequestNextAsync(log);
    }

    private async Task SubmitAsync(string question, string answer)
    {
        if (_busy || _record is null) return;
        var text = (answer ?? "").Trim();
        if (text.Length == 0) return;
        PersistDraft();
        var log = ConsultLog.Parse(RecordEngine.ValueOf(_record.Values, ConsultLog.Key));
        log.Add(new ConsultEntry { Question = (question ?? "").Trim(), Answer = text, Topic = _step?.Stage ?? "" });
        AppLog.Action("consult_submit", $"record={LogRedactor.ShortId(_record.Id)} index={log.Count} questionLen={(question ?? "").Trim().Length} answerLen={text.Length} draftLen={CurrentDraft().Length}");
        var encoded = ConsultLog.Encode(log);
        var id = _record.Id;
        Store.Mutate(rec =>
        {
            if (rec.Id == id) rec.Values[ConsultLog.Key] = encoded;
        });
        await RequestNextAsync(log);
    }

    private async Task RestartAsync()
    {
        if (_busy || _record is null) return;
        if (CurrentDraft().Trim().Length > 0 || ConsultLog.Parse(RecordEngine.ValueOf(_record.Values, ConsultLog.Key)).Count > 0)
        {
            if (!await Ui.ConfirmAsync("重新问诊？", "将清空当前问诊记录与现病史草稿，重新从主诉开始问诊。是否继续？", "重新开始")) return;
        }
        AppLog.Action("consult_restart", $"record={LogRedactor.ShortId(_record.Id)}");
        _step = null;
        _error = "";
        _selectedLabel = "";
        _answer = "";
        _answerBox = null;
        var id = _record.Id;
        Store.Mutate(rec =>
        {
            if (rec.Id != id) return;
            rec.Values.Remove(ConsultLog.Key);
            rec.Values.Remove(ConsultLog.DraftKey);
        });
        SetDraft("");
        await ConsultStartAsync();
    }

    private async Task ApplyDraftAsync()
    {
        if (_record is null) return;
        var draft = CurrentDraft().Trim();
        if (draft.Length == 0) return;
        var existing = RecordEngine.ValueOf(_record.Values, "hpi.story").Trim();
        if (existing.Length > 0 && existing != draft)
        {
            if (!await Ui.ConfirmAsync("替换现病史内容？", "现病史字段已有内容，将用当前草稿覆盖。是否继续？", "替换并返回")) return;
        }
        AppLog.Action("consult_apply_draft", $"chars={draft.Length}");
        var id = _record.Id;
        Store.Mutate(rec =>
        {
            if (rec.Id != id) return;
            rec.Values["hpi.story"] = draft;
            rec.Values[ConsultLog.DraftKey] = draft;
        });
        App.MainWindow?.BackToEditor();
    }

    // ------------------------------------------------------------ question UI

    private void RefreshQuestion()
    {
        if (_record is null || _template is null) return;
        var log = ConsultLog.Parse(RecordEngine.ValueOf(_record.Values, ConsultLog.Key));
        _questionHost.Children.Clear();

        var header = new Grid { ColumnSpacing = 8 };
        header.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        header.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        header.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        header.Children.Add(Ui.Glyph(Ico.Sparkle, 18, Ui.Brush("M3PrimaryBrush")));
        var headerTitle = new TextBlock { Text = "当前问题", FontSize = 15, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush"), VerticalAlignment = VerticalAlignment.Center };
        Grid.SetColumn(headerTitle, 1);
        header.Children.Add(headerTitle);
        var progress = Ui.Caption($"已回答 {log.Count} 问 · 仅限现病史");
        progress.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(progress, 2);
        header.Children.Add(progress);
        _questionHost.Children.Add(header);

        if (_busy)
        {
            var busy = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
            busy.Children.Add(new ProgressRing { IsActive = true, Width = 18, Height = 18 });
            busy.Children.Add(Ui.Txt("AI 正在思考下一个问题…（右侧草稿已保留，可继续修改）", "M3Caption"));
            _questionHost.Children.Add(busy);
        }
        else if (_error.Length > 0)
        {
            _questionHost.Children.Add(Ui.SoftPanel(Ui.Txt(_error, "M3Caption", Ui.Brush("M3ErrorBrush")), Ui.Brush("M3ErrorContainerBrush"), 10, 12));
            var actions = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
            actions.Children.Add(Ui.PrimaryButton("重试", async (_, _) => await RetryAsync(), Ico.Refresh));
            if (string.IsNullOrWhiteSpace(Store.ApiKey))
            {
                actions.Children.Add(Ui.GhostButton("去配置 AI", (_, _) => App.MainWindow?.Navigate("settings")));
            }
            actions.Children.Add(Ui.GhostButton("返回病历", (_, _) => App.MainWindow?.BackToEditor()));
            _questionHost.Children.Add(actions);
        }
        else if (_step is null)
        {
            _questionHost.Children.Add(Ui.Caption("点击「开始问诊」获取第一个现病史问题。"));
            var startBtn = Ui.PrimaryButton("开始问诊", async (_, _) => await ConsultStartAsync(), Ico.Sparkle);
            startBtn.HorizontalAlignment = HorizontalAlignment.Left;
            _questionHost.Children.Add(startBtn);
        }
        else if (!_step.Finished && _step.Options.Count == 0 && _step.PlainText.Length > 0)
        {
            _questionHost.Children.Add(Ui.SoftPanel(Ui.Txt(_step.Question, "M3Body"), Ui.Brush("M3CardBrush"), 10, 12, Ui.Brush("M3OutlineSoftBrush")));
            var retry = Ui.PrimaryButton("重试（要求返回选项）", async (_, _) => await RetryAsync(), Ico.Refresh);
            retry.HorizontalAlignment = HorizontalAlignment.Left;
            _questionHost.Children.Add(retry);
        }
        else if (_step.Finished)
        {
            var summary = new StackPanel { Spacing = 4 };
            summary.Children.Add(new TextBlock { Text = "问诊小结", FontSize = 14, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnPrimaryContainerBrush") });
            summary.Children.Add(Ui.Txt(_step.Summary.Length > 0 ? _step.Summary : _step.Question, "M3Caption", Ui.Brush("M3OnPrimaryContainerBrush")));
            _questionHost.Children.Add(Ui.SoftPanel(summary, Ui.Brush("M3PrimaryContainerBrush"), 12, 12));
            _questionHost.Children.Add(Ui.Caption("本次问诊已完成。请核对并修改右侧现病史草稿，然后写入病历；既往史、个人史、家族史等请返回病历对应章节填写。"));
            var again = Ui.SecondaryButton("重新问诊", async (_, _) => await RestartAsync(), Ico.Refresh);
            again.HorizontalAlignment = HorizontalAlignment.Left;
            _questionHost.Children.Add(again);
        }
        else
        {
            if (_step.Stage.Length > 0)
                _questionHost.Children.Add(Ui.Chip(_step.Stage, Ui.Brush("M3PrimaryContainerBrush"), Ui.Brush("M3OnPrimaryContainerBrush")));
            _questionHost.Children.Add(new TextBlock
            {
                Text = _step.Question,
                FontSize = 15.5,
                FontWeight = FontWeights.SemiBold,
                Foreground = Ui.Brush("M3OnSurfaceBrush"),
                TextWrapping = TextWrapping.Wrap,
            });
            _questionHost.Children.Add(Ui.Caption("每次只问一个现病史问题；带「直接下一步」的选项点击即可提交，其余选项需填写内容后提交。"));

            if (_step.Options.Count == 0)
            {
                _questionHost.Children.Add(Ui.Caption("AI 未给出可点击选项，请重试。"));
                var retry = Ui.PrimaryButton("重试", async (_, _) => await RetryAsync(), Ico.Refresh);
                retry.HorizontalAlignment = HorizontalAlignment.Left;
                _questionHost.Children.Add(retry);
            }
            else
            {
                ConsultOption? selected = null;
                foreach (var option in _step.Options)
                {
                    var captured = option;
                    var isChoice = option.InputType == "choice";
                    var isSel = _selectedLabel == option.Label;
                    var content = new StackPanel { Spacing = 2 };
                    var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
                    row.Children.Add(new TextBlock
                    {
                        Text = option.Label,
                        FontSize = 13.5,
                        FontWeight = FontWeights.SemiBold,
                        Foreground = isSel ? Ui.Brush("M3OnPrimaryContainerBrush") : Ui.Brush("M3OnSurfaceBrush"),
                    });
                    if (isChoice)
                        row.Children.Add(Ui.Chip("直接下一步 →", Ui.Brush("M3PrimaryContainerBrush"), Ui.Brush("M3OnPrimaryContainerBrush")));
                    if (option.InputType is "number" or "decimal")
                        row.Children.Add(Ui.Chip("数字" + (option.Unit.Length > 0 ? " · " + option.Unit : ""), Ui.Brush("M3SecondaryContainerBrush"), Ui.Brush("M3OnSecondaryContainerBrush")));
                    content.Children.Add(row);
                    if (option.Hint.Length > 0) content.Children.Add(Ui.Caption(option.Hint));
                    var optBtn = new Button
                    {
                        Content = content,
                        HorizontalAlignment = HorizontalAlignment.Stretch,
                        HorizontalContentAlignment = HorizontalAlignment.Left,
                        Background = isSel ? Ui.Brush("M3PrimaryContainerBrush") : Ui.Brush("M3CardBrush"),
                        Foreground = isSel ? Ui.Brush("M3OnPrimaryContainerBrush") : Ui.Brush("M3OnSurfaceBrush"),
                        BorderBrush = isSel ? Ui.Brush("M3PrimaryBrush") : Ui.Brush("M3OutlineSoftBrush"),
                        BorderThickness = new Thickness(isSel ? 1.5 : 1),
                        CornerRadius = new CornerRadius(12),
                        Padding = new Thickness(12, 9, 12, 9),
                    };
                    optBtn.Click += async (_, _) =>
                    {
                        if (_busy) return;
                        if (captured.InputType == "choice")
                        {
                            _selectedLabel = captured.Label;
                            _answer = "";
                            _answerBox = null;
                            await SubmitAsync(_step?.Question ?? "", captured.Label);
                            return;
                        }
                        _selectedLabel = captured.Label;
                        _answer = "";
                        _answerBox = null;
                        RefreshQuestion();
                    };
                    _questionHost.Children.Add(optBtn);
                    if (isSel && !isChoice) selected = option;
                }
                if (selected is not null)
                {
                    _questionHost.Children.Add(BuildAnswerBox(_step, selected));
                }
                else
                {
                    _questionHost.Children.Add(Ui.Caption("带「直接下一步」标记的选项点击后直接作为回答提交；其余选项点击后填写内容再提交。"));
                }
            }
        }

        if (log.Count > 0)
        {
            var historyBtn = Ui.GhostButton(_showHistory ? $"收起问诊记录（{log.Count}）" : $"查看问诊记录（{log.Count}）", (_, _) =>
            {
                _showHistory = !_showHistory;
                RefreshQuestion();
            });
            historyBtn.HorizontalAlignment = HorizontalAlignment.Left;
            _questionHost.Children.Add(historyBtn);
            if (_showHistory)
            {
                var hist = new StackPanel { Spacing = 6 };
                for (var i = 0; i < log.Count; i++)
                {
                    var entry = log[i];
                    hist.Children.Add(new TextBlock { Text = $"{i + 1}. {entry.Question}", FontSize = 12, Foreground = Ui.Brush("M3TextSecondaryBrush"), TextWrapping = TextWrapping.Wrap });
                    hist.Children.Add(new TextBlock { Text = "回答：" + entry.Answer, FontSize = 12.5, Foreground = Ui.Brush("M3OnSurfaceBrush"), TextWrapping = TextWrapping.Wrap });
                }
                _questionHost.Children.Add(Ui.SoftPanel(hist, Ui.Brush("M3CardBrush"), 10, 12, Ui.Brush("M3OutlineSoftBrush")));
            }
        }
        _questionHost.Children.Add(Ui.Caption("AI 生成的问题与现病史草稿仅供参考，请结合患者实际回答逐项核对后使用；涉及危急征象请立即按临床规范处置。"));
    }

    private UIElement BuildAnswerBox(ConsultStep step, ConsultOption option)
    {
        var isNum = option.InputType == "number";
        var isDec = option.InputType == "decimal";
        var numeric = isNum || isDec;
        var stack = new StackPanel { Spacing = 8 };
        stack.Children.Add(new TextBlock { Text = "已选择：" + option.Label, FontSize = 13.5, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush") });
        if (option.Hint.Length > 0) stack.Children.Add(Ui.Caption(option.Hint));

        var label = numeric ? "填写数值" + (option.Unit.Length > 0 ? $"（{option.Unit}）" : "") : "填写具体内容";
        var placeholder = option.Placeholder.Length > 0 ? option.Placeholder : (option.Hint.Length > 0 ? option.Hint : "请填写患者的实际情况");
        var box = Ui.Input(_answer, placeholder, multiline: !numeric, minHeight: numeric ? 0 : 70).WithHeader(label);
        if (numeric) box.InputScope = new InputScope { Names = { new InputScopeName(InputScopeNameValue.Number) } };
        var filtering = false;
        box.TextChanged += (_, _) =>
        {
            if (filtering) return;
            var text = box.Text ?? "";
            if (numeric)
            {
                var filtered = new string(text.Where(ch => char.IsDigit(ch) || (isDec && ch == '.')).ToArray());
                if (filtered.Length > 8) filtered = filtered[..8];
                if (filtered != text)
                {
                    filtering = true;
                    box.Text = filtered;
                    box.SelectionStart = filtered.Length;
                    filtering = false;
                }
                _answer = filtered;
            }
            else
            {
                if (text.Length > 600) text = text[..600];
                _answer = text;
            }
        };
        _answerBox = box;
        stack.Children.Add(box);

        var actions = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        var submit = Ui.PrimaryButton("提交并继续", async (_, _) =>
        {
            var raw = (_answerBox?.Text ?? _answer).Trim();
            if (raw.Length == 0) return;
            var value = numeric && option.Unit.Length > 0 && !raw.EndsWith(option.Unit, StringComparison.Ordinal) ? raw + option.Unit : raw;
            _answer = "";
            _answerBox = null;
            await SubmitAsync(step.Question, value);
        }, Ico.Send);
        actions.Children.Add(submit);
        actions.Children.Add(Ui.Caption("回答保存在本机并整理进右侧现病史草稿"));
        stack.Children.Add(actions);
        return Ui.SoftPanel(stack, Ui.Brush("M3CardBrush"), 12, 12, Ui.Brush("M3OutlineSoftBrush"));
    }
}
