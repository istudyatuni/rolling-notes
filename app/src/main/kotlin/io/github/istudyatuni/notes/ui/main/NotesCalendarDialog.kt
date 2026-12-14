package io.github.istudyatuni.notes.ui.main

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerFormatter
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.istudyatuni.notes.R
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotesCalendarDialog(
  day: LocalDate,
  today: LocalDate,
  noteDays: Set<LocalDate>,
  onDismiss: () -> Unit,
  onSelectDay: (LocalDate) -> Unit,
  confirmLabel: @Composable (LocalDate) -> String = { stringResource(R.string.confirm_day) },
  canConfirmDay: (LocalDate) -> Boolean = { true },
  latestDay: LocalDate? = today,
  busy: Boolean = false,
  errorMessage: String? = null,
  message: String? = null,
) {
  val locale = LocalConfiguration.current.locales[0]
  val dateFormatter = remember { DatePickerDefaults.dateFormatter() }
  val numberFormatter = remember(locale) { NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = false } }
  val firstYear = minOf(day.year, DatePickerDefaults.YearRange.first)
  val firstMonth = YearMonth.of(firstYear, 1)
  val lastYear = latestDay?.year ?: maxOf(today.year, DatePickerDefaults.YearRange.last)
  val yearCount = lastYear - firstYear + 1
  val pageCount = yearCount * 12
  val initialDay = latestDay?.let { minOf(day, it) } ?: day
  val pagerState = rememberPagerState(
    initialPage = ChronoUnit.MONTHS.between(firstMonth, YearMonth.from(initialDay)).toInt(),
    pageCount = { pageCount },
  )
  val month = firstMonth.plusMonths(pagerState.currentPage.toLong())
  val scope = rememberCoroutineScope()
  var selection by rememberSaveable { mutableStateOf(day.toEpochDay()) }
  val selectedDay = LocalDate.ofEpochDay(selection)
  var choosingYear by rememberSaveable { mutableStateOf(false) }

  CalendarDialog(
    onDismiss = onDismiss,
    actions = {
      TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) }
      TextButton(
        onClick = { onSelectDay(selectedDay) },
        enabled = !busy && (latestDay == null || selectedDay <= latestDay) && canConfirmDay(selectedDay),
      ) {
        Text(confirmLabel(selectedDay))
      }
    },
  ) {
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
      DatePickerDefaults.DatePickerTitle(
        displayMode = DisplayMode.Picker,
        modifier = Modifier.padding(start = 24.dp, top = 16.dp, end = 24.dp),
      )
      DatePickerDefaults.DatePickerHeadline(
        selectedDateMillis = selectedDay.utcDayMillis(),
        displayMode = DisplayMode.Picker,
        dateFormatter = dateFormatter,
        modifier = Modifier.padding(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 16.dp),
      )
      if (message != null) {
        Text(message, modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp))
      }
      if (errorMessage != null) {
        Text(errorMessage, modifier = Modifier.padding(horizontal = 24.dp), color = MaterialTheme.colorScheme.error)
      }
      HorizontalDivider()
      Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
          TextButton(onClick = { choosingYear = !choosingYear }) {
            Text(
              dateFormatter.formatMonthYear(month.atDay(1).utcDayMillis(), locale).orEmpty(),
              modifier = Modifier.weight(1f, fill = false),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
          }
        }
        if (!choosingYear) {
          IconButton(
            onClick = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) } },
            enabled = pagerState.currentPage > 0,
          ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.previous_month))
          }
          IconButton(
            onClick = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) } },
            enabled = pagerState.currentPage < pageCount - 1,
          ) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.next_month))
          }
        }
      }
      if (choosingYear) {
        LazyVerticalGrid(
          columns = GridCells.Fixed(3),
          modifier = Modifier.fillMaxWidth().height(CalendarCellHeight * 7),
          state = rememberLazyGridState(initialFirstVisibleItemIndex = maxOf(0, month.year - firstYear - 3)),
        ) {
          items(yearCount) { index ->
            TextButton(onClick = {
              pagerState.requestScrollToPage(index * 12 + month.monthValue - 1)
              choosingYear = false
            }) {
              Text(numberFormatter.format((firstYear + index).toLong()))
            }
          }
        }
      } else {
        CalendarWeekdays(locale)
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth()) { page ->
          CalendarMonth(
            month = firstMonth.plusMonths(page.toLong()),
            today = today,
            latestDay = latestDay,
            selectedDay = selectedDay,
            noteDays = noteDays,
            locale = locale,
            dateFormatter = dateFormatter,
            numberFormatter = numberFormatter,
            onSelect = { selection = it.toEpochDay() },
          )
        }
      }
    }
  }
}

// DatePickerDialog caps the height at 568 dp, leaving no room for transfer warnings.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalendarDialog(
  onDismiss: () -> Unit,
  actions: @Composable () -> Unit,
  content: @Composable ColumnScope.() -> Unit,
) {
  BasicAlertDialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      modifier = Modifier.width(360.dp),
      shape = DatePickerDefaults.shape,
      color = DatePickerDefaults.colors().containerColor,
      tonalElevation = DatePickerDefaults.TonalElevation,
    ) {
      Column {
        content()
        FlowRow(
          modifier = Modifier.fillMaxWidth().padding(end = 6.dp, bottom = 8.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          actions()
        }
      }
    }
  }
}

@Composable
private fun CalendarWeekdays(locale: Locale) {
  val firstDay = WeekFields.of(locale).firstDayOfWeek
  Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
    repeat(7) { index ->
      val weekday = firstDay.plus(index.toLong())
      Box(Modifier.weight(1f).height(CalendarCellHeight), contentAlignment = Alignment.Center) {
        Text(
          weekday.getDisplayName(TextStyle.NARROW_STANDALONE, locale),
          modifier = Modifier.clearAndSetSemantics { contentDescription = weekday.getDisplayName(TextStyle.FULL, locale) },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalendarMonth(
  month: YearMonth,
  today: LocalDate,
  latestDay: LocalDate?,
  selectedDay: LocalDate,
  noteDays: Set<LocalDate>,
  locale: Locale,
  dateFormatter: DatePickerFormatter,
  numberFormatter: NumberFormat,
  onSelect: (LocalDate) -> Unit,
) {
  val firstDay = WeekFields.of(locale).firstDayOfWeek
  val offset = (month.atDay(1).dayOfWeek.value - firstDay.value + 7) % 7
  val daysInMonth = month.lengthOfMonth()
  Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
    repeat(6) { week ->
      Row(Modifier.fillMaxWidth()) {
        repeat(7) { weekday ->
          val dayOfMonth = week * 7 + weekday - offset + 1
          Box(Modifier.weight(1f).height(CalendarCellHeight), contentAlignment = Alignment.Center) {
            if (dayOfMonth in 1..daysInMonth) {
              val date = month.atDay(dayOfMonth)
              CalendarDay(
                label = dateFormatter.formatDate(date.utcDayMillis(), locale, forContentDescription = true).orEmpty(),
                number = numberFormatter.format(dayOfMonth.toLong()),
                selected = date == selectedDay,
                isToday = date == today,
                hasNotes = date in noteDays,
                enabled = latestDay == null || date <= latestDay,
                onClick = { onSelect(date) },
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun CalendarDay(
  label: String,
  number: String,
  selected: Boolean,
  isToday: Boolean,
  hasNotes: Boolean,
  enabled: Boolean,
  onClick: () -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  val contentColor = when {
    selected -> colors.onPrimary
    !enabled -> colors.onSurface.copy(alpha = 0.38f)
    isToday -> colors.primary
    else -> colors.onSurface
  }
  val noteStatus = if (hasNotes) stringResource(R.string.calendar_day_has_notes) else null
  Surface(
    selected = selected,
    onClick = onClick,
    modifier = Modifier.size(40.dp).semantics {
      role = Role.Button
      contentDescription = label
      if (noteStatus != null) stateDescription = noteStatus
    },
    enabled = enabled,
    shape = CircleShape,
    color = if (selected) colors.primary else Color.Transparent,
    contentColor = contentColor,
    border = if (isToday && !selected) BorderStroke(1.dp, colors.primary) else null,
  ) {
    Box(contentAlignment = Alignment.Center) {
      Text(number, modifier = Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodyMedium)
      if (hasNotes) {
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).size(4.dp).background(contentColor, CircleShape))
      }
    }
  }
}

private val CalendarCellHeight = 48.dp

private fun LocalDate.utcDayMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
