using EasyCase.Core;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;

namespace EasyCase.Pages;

/// <summary>
/// AI guided HPI consultation (智能问诊): after the chief complaint is filled, the model proposes the next
/// consultation direction as clickable options; the student picks one, types/dictates the answer, and the
/// loop continues until the history is comprehensive, then the model's HPI draft can be written to the record.
/// </summary>
public sealed partial class EditorPage
{
    private string? _consultRecordId;
    private bool _consultOpen;
    private ConsultStep? _consultStep;
    private bool _consultBusy;
    private string _consultError = "";
    private string _consultSelectedLabel = "";
    private string _consultAnswer = "";
    private bool _consultShowHistory;
    private bool _consultDraftApplied;
    private TextBox? _consultAnswerBox;

    private void ResetConsultIfRecordChanged()
    {
        var id = _record?.Id;
        if (_consultRecordId == id) return;
        _consultRecordId = id;
        _consultOpen = false;
        _consultStep = null;
        _consultBusy = false;
        _consultError = "";
        _consultSelectedLabel = "";
        _consultAnswer = "";
        _consultShowHistory = false;
        _consultDraftApplied = false;
        _consultAnswerBox = null;
    }

    /// <summary>Entry card placed between 主诉 and 现病史 for the comprehensive multi-section AI consultation.</summary>
    private Border BuildAiConsultEntryCard()
    {
        var stack = new StackPanel { Spacing = 8 };
        var head = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        head.Children.Add(Ui.Glyph(Ico.Sparkle, 20, Ui.Brush("M3PrimaryBrush")));
        head.Children.Add(new TextBlock
        {
            Text = "AI 智能问诊",
            FontSize = 16,
            FontWeight = FontWeights.SemiBold,
            Foreground = Ui.Brush("M3OnPrimaryContainerBrush"),
            VerticalAlignment = VerticalAlignment.Center,
        });
        stack.Children.Add(head);
        stack.Children.Add(Ui.Txt(
            "围绕主诉一问一答，一次问诊即可采集现病史、专科问诊、既往史、个人史、婚育史/月经史、家族史等内容，问清后按章节草稿一次性写入对应病历字段。",
            "M3Caption", Ui.Brush("M3OnPrimaryContainerBrush")));
        var button = Ui.PrimaryButton("开始 AI 智能问诊", (_, _) => App.MainWindow?.OpenConsult(), Ico.Sparkle);
        button.HorizontalAlignment = HorizontalAlignment.Left;
        stack.Children.Add(button);
        return new Border
        {
            Background = Ui.Brush("M3PrimaryContainerBrush"),
            BorderBrush = Ui.Brush("M3PrimaryBrush"),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(20),
            Padding = new Thickness(16, 14, 16, 14),
            Child = stack,
        };
    }

    private async Task ToggleConsultAsync()
    {
        if (_consultOpen)
        {
            _consultOpen = false;
            RebuildFormPreservingScroll();
            return;
        }
        _consultOpen = true;
        RebuildFormPreservingScroll();
        if (_consultStep is null && !_consultBusy) await ConsultStartAsync();
    }

    private async Task ConsultStartAsync()
    {
        if (_record is null || _template is null || _consultBusy) return;
        if (string.IsNullOrWhiteSpace(Store.ApiKey))
        {
            _consultError = "尚未配置 AI 服务 API Key。请到「设置 → AI 助手」配置后再使用智能问诊；未配置时仍可使用「引导式采集」。";
            RebuildFormPreservingScroll();
            return;
        }
        if (string.IsNullOrWhiteSpace(RecordEngine.ValueOf(_record.Values, "chief.complaint")))
        {
            _consultError = "请先填写主诉，再开始 AI 智能问诊。";
            RebuildFormPreservingScroll();
            return;
        }
        var log = ConsultLog.Parse(RecordEngine.ValueOf(_record.Values, ConsultLog.Key));
        await RequestConsultNextAsync(log);
    }

    private async Task RequestConsultNextAsync(List<ConsultEntry> log)
    {
        if (_record is null || _template is null || _consultBusy) return;
        var messages = AiPrompts.ConsultMessages(_template, _record, Store.Catalog, log);
        var recordId = _record.Id;
        _consultBusy = true;
        _consultError = "";
        _consultStep = null;
        _consultAnswerBox = null;
        RebuildFormPreservingScroll();
        try
        {
            var content = await AiClient.ChatAsync(Store.Settings, Store.ApiKey, messages);
            var step = AiParser.ParseConsult(content);
            if (_record?.Id != recordId) return;
            _consultStep = step;
            _consultSelectedLabel = "";
            _consultAnswer = "";
            _consultDraftApplied = false;
        }
        catch (Exception e)
        {
            if (_record?.Id == recordId) _consultError = string.IsNullOrWhiteSpace(e.Message) ? "AI 请求失败，请稍后重试。" : e.Message;
        }
        finally
        {
            _consultBusy = false;
            if (_record?.Id == recordId)
            {
                _consultAnswerBox = null;
                RebuildFormPreservingScroll();
            }
        }
    }

    private async Task ConsultRetryAsync()
    {
        if (_consultBusy || _record is null) return;
        if (_consultStep is { Finished: true }) return;
        await RequestConsultNextAsync(ConsultLog.Parse(RecordEngine.ValueOf(_record.Values, ConsultLog.Key)));
    }

    private async Task ConsultSubmitAsync(string question, string answer)
    {
        if (_consultBusy || _record is null) return;
        var text = (answer ?? "").Trim();
        if (text.Length == 0) return;
        var log = ConsultLog.Parse(RecordEngine.ValueOf(_record.Values, ConsultLog.Key));
        log.Add(new ConsultEntry { Question = (question ?? "").Trim(), Answer = text, Topic = _consultStep?.Stage ?? "" });
        var encoded = ConsultLog.Encode(log);
        Store.Mutate(rec => rec.Values[ConsultLog.Key] = encoded);
        await RequestConsultNextAsync(log);
    }

    private async Task ConsultRestartAsync()
    {
        if (_consultBusy || _record is null) return;
        _consultStep = null;
        _consultError = "";
        _consultSelectedLabel = "";
        _consultAnswer = "";
        _consultDraftApplied = false;
        Store.Mutate(rec => rec.Values.Remove(ConsultLog.Key));
        await ConsultStartAsync();
    }

    private void ConsultApplyDraft()
    {
        var draft = _consultStep?.Draft?.Trim() ?? "";
        if (draft.Length == 0)
        {
            ShowToast("AI 未返回现病史草稿，请重试或使用「引导式采集」", InfoBarSeverity.Warning);
            return;
        }
        ApplyExternalValue("hpi.story", draft);
        _consultDraftApplied = true;
        RebuildFormPreservingScroll();
        ShowToast("已写入现病史草稿，请结合病情逐项核对修改", InfoBarSeverity.Success);
    }

    private UIElement BuildConsultPanel()
    {
        var record = _record!;
        var log = ConsultLog.Parse(RecordEngine.ValueOf(record.Values, ConsultLog.Key));
        var step = _consultStep;
        var chief = RecordEngine.ValueOf(record.Values, "chief.complaint").Trim();
        var stack = new StackPanel { Spacing = 10 };

        // Header
        var header = new Grid { ColumnSpacing = 8 };
        header.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        header.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        var titles = new StackPanel { Spacing = 1 };
        titles.Children.Add(new TextBlock { Text = "AI 智能问诊", FontSize = 14, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnPrimaryContainerBrush") });
        titles.Children.Add(Ui.Caption(log.Count == 0 ? "从主诉出发逐步给出问诊方向；点击「直接下一步」选项或填写内容后提交" : $"已记录 {log.Count} 个问诊方向"));
        header.Children.Add(titles);
        var restartBtn = Ui.GhostButton("重新开始", async (_, _) => await ConsultRestartAsync());
        restartBtn.IsEnabled = !_consultBusy && !string.IsNullOrWhiteSpace(Store.ApiKey) && chief.Length > 0;
        Grid.SetColumn(restartBtn, 1);
        header.Children.Add(restartBtn);
        stack.Children.Add(header);

        if (chief.Length == 0)
        {
            stack.Children.Add(Ui.SoftPanel(
                Ui.Txt("请先在上方填写「主诉」，AI 才能围绕主诉给出针对性的问诊方向。", "M3Body", Ui.Brush("M3OnTertiaryContainerBrush")),
                Ui.Brush("M3TertiaryContainerBrush"), 10, 12));
            var startBtn = Ui.PrimaryButton("开始智能问诊", async (_, _) => await ConsultStartAsync(), Ico.Sparkle);
            startBtn.HorizontalAlignment = HorizontalAlignment.Left;
            stack.Children.Add(startBtn);
        }
        else
        {
            if (log.Count > 0)
            {
                var historyBtn = Ui.GhostButton(_consultShowHistory ? $"收起问诊记录（{log.Count}）" : $"查看问诊记录（{log.Count}）", (_, _) =>
                {
                    _consultShowHistory = !_consultShowHistory;
                    RebuildFormPreservingScroll();
                });
                historyBtn.HorizontalAlignment = HorizontalAlignment.Left;
                stack.Children.Add(historyBtn);
                if (_consultShowHistory)
                {
                    var histStack = new StackPanel { Spacing = 6 };
                    for (var i = 0; i < log.Count; i++)
                    {
                        var entry = log[i];
                        histStack.Children.Add(new TextBlock { Text = $"{i + 1}. {entry.Question}", FontSize = 12, Foreground = Ui.Brush("M3TextSecondaryBrush"), TextWrapping = TextWrapping.Wrap });
                        histStack.Children.Add(new TextBlock { Text = "回答：" + entry.Answer, FontSize = 12.5, Foreground = Ui.Brush("M3OnSurfaceBrush"), TextWrapping = TextWrapping.Wrap });
                    }
                    stack.Children.Add(Ui.SoftPanel(histStack, Ui.Brush("M3CardBrush"), 10, 12));
                }
            }

            if (_consultBusy)
            {
                var busy = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
                busy.Children.Add(new ProgressRing { IsActive = true, Width = 18, Height = 18 });
                busy.Children.Add(Ui.Txt("AI 正在思考下一个问诊方向…", "M3Caption"));
                stack.Children.Add(busy);
            }
            else if (_consultError.Length > 0)
            {
                stack.Children.Add(Ui.SoftPanel(Ui.Txt(_consultError, "M3Caption", Ui.Brush("M3ErrorBrush")), Ui.Brush("M3ErrorContainerBrush"), 10, 12));
                var actions = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
                actions.Children.Add(Ui.SecondaryButton("重试", async (_, _) =>
                {
                    if (log.Count == 0) await ConsultStartAsync(); else await ConsultRetryAsync();
                }, Ico.Refresh));
                if (string.IsNullOrWhiteSpace(Store.ApiKey))
                {
                    actions.Children.Add(Ui.GhostButton("去配置 AI", (_, _) => App.MainWindow?.Navigate("settings")));
                }
                stack.Children.Add(actions);
            }
            else if (step is null)
            {
                stack.Children.Add(Ui.Caption("点击「开始智能问诊」获取第一个问诊方向。"));
                var startBtn = Ui.PrimaryButton("开始智能问诊", async (_, _) => await ConsultStartAsync(), Ico.Sparkle);
                startBtn.HorizontalAlignment = HorizontalAlignment.Left;
                stack.Children.Add(startBtn);
            }
            else if (!step.Finished && step.Options.Count == 0 && step.PlainText.Length > 0)
            {
                stack.Children.Add(Ui.SoftPanel(Ui.Txt(step.Question, "M3Body"), Ui.Brush("M3CardBrush"), 10, 12));
                var retry = Ui.PrimaryButton("重试（要求返回选项）", async (_, _) => await ConsultRetryAsync(), Ico.Refresh);
                retry.HorizontalAlignment = HorizontalAlignment.Left;
                stack.Children.Add(retry);
            }
            else if (step.Finished)
            {
                stack.Children.Add(BuildConsultFinished(step));
            }
            else
            {
                if (step.Stage.Length > 0) stack.Children.Add(Ui.Chip(step.Stage, Ui.Brush("M3PrimaryContainerBrush"), Ui.Brush("M3OnPrimaryContainerBrush")));
                stack.Children.Add(new TextBlock { Text = step.Question, FontSize = 14, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush"), TextWrapping = TextWrapping.Wrap });

                if (step.Options.Count == 0)
                {
                    stack.Children.Add(Ui.Caption("AI 未给出可点击选项，请重试。"));
                    var retry = Ui.PrimaryButton("重试", async (_, _) => await ConsultRetryAsync(), Ico.Refresh);
                    retry.HorizontalAlignment = HorizontalAlignment.Left;
                    stack.Children.Add(retry);
                }
                else
                {
                    ConsultOption? selected = null;
                    foreach (var option in step.Options)
                    {
                        var captured = option;
                        var isChoice = option.InputType == "choice";
                        var isSel = _consultSelectedLabel == option.Label;
                        var content = new StackPanel { Spacing = 2 };
                        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
                        row.Children.Add(new TextBlock { Text = option.Label, FontSize = 13.5, FontWeight = FontWeights.SemiBold, Foreground = isSel ? Ui.Brush("M3OnPrimaryContainerBrush") : Ui.Brush("M3OnSurfaceBrush") });
                        if (isChoice)
                        {
                            row.Children.Add(Ui.Chip("直接下一步 →", Ui.Brush("M3PrimaryContainerBrush"), Ui.Brush("M3OnPrimaryContainerBrush")));
                        }
                        if (option.InputType is "number" or "decimal")
                        {
                            row.Children.Add(Ui.Chip("数字" + (option.Unit.Length > 0 ? " · " + option.Unit : ""), Ui.Brush("M3SecondaryContainerBrush"), Ui.Brush("M3OnSecondaryContainerBrush")));
                        }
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
                            if (captured.InputType == "choice")
                            {
                                _consultSelectedLabel = captured.Label;
                                _consultAnswer = "";
                                _consultAnswerBox = null;
                                await ConsultSubmitAsync(step.Question, captured.Label);
                                return;
                            }
                            _consultSelectedLabel = captured.Label;
                            _consultAnswer = "";
                            _consultAnswerBox = null;
                            RebuildFormPreservingScroll();
                        };
                        stack.Children.Add(optBtn);
                        if (isSel && !isChoice) selected = option;
                    }

                    if (selected is not null)
                    {
                        stack.Children.Add(BuildConsultAnswerBox(step, selected));
                    }
                    else
                    {
                        stack.Children.Add(Ui.Caption("带「直接下一步」标记的选项点击后直接作为回答提交；其余选项点击后填写内容再提交。"));
                    }
                }
            }
        }
        stack.Children.Add(Ui.Caption("AI 生成的问诊方向与现病史草稿仅供参考，请结合患者实际回答核对后使用。"));
        return Ui.SoftPanel(stack, Ui.Brush("M3SecondaryContainerBrush"), 14, 16, Ui.Brush("M3OutlineSoftBrush"));
    }

    private UIElement BuildConsultAnswerBox(ConsultStep step, ConsultOption option)
    {
        var isNum = option.InputType == "number";
        var isDec = option.InputType == "decimal";
        var numeric = isNum || isDec;
        var stack = new StackPanel { Spacing = 8 };
        stack.Children.Add(new TextBlock { Text = "已选择：" + option.Label, FontSize = 13.5, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnSurfaceBrush") });
        if (option.Hint.Length > 0) stack.Children.Add(Ui.Caption(option.Hint));

        var label = numeric ? "填写数值" + (option.Unit.Length > 0 ? $"（{option.Unit}）" : "") : "填写具体内容";
        var placeholder = option.Placeholder.Length > 0 ? option.Placeholder : (option.Hint.Length > 0 ? option.Hint : "请填写患者的实际情况");
        var box = Ui.Input(_consultAnswer, placeholder, multiline: !numeric, minHeight: numeric ? 0 : 70).WithHeader(label);
        if (numeric) box.InputScope = new InputScope { Names = { new InputScopeName(isNum ? InputScopeNameValue.Number : InputScopeNameValue.NumberFullWidth) } };
        var filtering = false;
        box.TextChanged += (_, _) =>
        {
            if (filtering || _suppressEdits) return;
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
                _consultAnswer = filtered;
            }
            else
            {
                if (text.Length > 600) text = text[..600];
                _consultAnswer = text;
            }
        };
        _consultAnswerBox = box;
        stack.Children.Add(box);

        var actions = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        var submit = Ui.PrimaryButton("提交并继续", async (_, _) =>
        {
            var raw = (_consultAnswerBox?.Text ?? _consultAnswer).Trim();
            if (raw.Length == 0) return;
            var value = numeric && option.Unit.Length > 0 && !raw.EndsWith(option.Unit, StringComparison.Ordinal) ? raw + option.Unit : raw;
            _consultAnswer = "";
            _consultAnswerBox = null;
            await ConsultSubmitAsync(step.Question, value);
        }, Ico.Send);
        actions.Children.Add(submit);
        actions.Children.Add(BuildVoiceButton(
            () => _consultAnswer,
            text =>
            {
                var next = numeric
                    ? new string(text.Where(ch => char.IsDigit(ch) || (isDec && ch == '.')).ToArray().Take(8).ToArray())
                    : Dictation.Append(_consultAnswer, text);
                if (next.Length > 600 && !numeric) next = next[..600];
                _consultAnswer = next;
                if (_consultAnswerBox is not null) _consultAnswerBox.Text = next;
            }));
        actions.Children.Add(Ui.Caption("回答保存在本机病历草稿中，问诊完成后可一键写入现病史"));
        stack.Children.Add(actions);
        return Ui.SoftPanel(stack, Ui.Brush("M3CardBrush"), 12, 12, Ui.Brush("M3OutlineSoftBrush"));
    }

    private UIElement BuildConsultFinished(ConsultStep step)
    {
        var stack = new StackPanel { Spacing = 8 };
        var summary = new StackPanel { Spacing = 4 };
        summary.Children.Add(new TextBlock { Text = "问诊小结", FontSize = 13.5, FontWeight = FontWeights.SemiBold, Foreground = Ui.Brush("M3OnPrimaryContainerBrush") });
        summary.Children.Add(Ui.Txt(step.Summary.Length > 0 ? step.Summary : step.Question, "M3Caption", Ui.Brush("M3OnPrimaryContainerBrush")));
        stack.Children.Add(Ui.SoftPanel(summary, Ui.Brush("M3PrimaryContainerBrush"), 12, 12));

        if (step.Draft.Length > 0)
        {
            var draft = new StackPanel { Spacing = 4 };
            draft.Children.Add(Ui.Label("现病史草稿（AI 生成 · 需核对）"));
            draft.Children.Add(Ui.Txt(step.Draft, "M3Body"));
            stack.Children.Add(Ui.SoftPanel(draft, Ui.Brush("M3CardBrush"), 12, 12, Ui.Brush("M3OutlineSoftBrush")));
            var buttons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
            buttons.Children.Add(Ui.PrimaryButton(_consultDraftApplied ? "再次写入现病史" : "写入现病史", async (_, _) =>
            {
                var existing = RecordEngine.ValueOf(_record!.Values, "hpi.story").Trim();
                if (existing.Length > 0 && !_consultDraftApplied)
                {
                    if (!await Ui.ConfirmAsync("替换现病史内容？", "现病史已有内容，AI 生成的草稿会覆盖当前文本。是否继续？", "替换")) return;
                }
                ConsultApplyDraft();
            }, Ico.Save));
            buttons.Children.Add(Ui.SecondaryButton("重新问诊", async (_, _) => await ConsultRestartAsync(), Ico.Refresh));
            stack.Children.Add(buttons);
            if (_consultDraftApplied) stack.Children.Add(Ui.Txt("已写入现病史字段，请在下方现病史文本框中核对修改。", "M3Caption", Ui.Brush("M3SuccessBrush")));
        }
        else
        {
            stack.Children.Add(Ui.Caption("AI 认为问诊已较为全面，但未返回现病史草稿。可重新问诊或使用「引导式采集」合成。"));
            var restart = Ui.SecondaryButton("重新问诊", async (_, _) => await ConsultRestartAsync(), Ico.Refresh);
            restart.HorizontalAlignment = HorizontalAlignment.Left;
            stack.Children.Add(restart);
        }
        return stack;
    }
}
