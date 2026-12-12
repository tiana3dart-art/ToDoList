package com.example.todolist.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.todolist.ui.screens.AddEditTaskScreen
import com.example.todolist.ui.screens.BackupScreen
import com.example.todolist.ui.screens.CompletedTasksScreen
import com.example.todolist.ui.screens.GoogleTasksScreen
import com.example.todolist.ui.screens.TaskListScreen
import com.example.todolist.viewmodel.TaskViewModel

sealed class Screen(val route: String) {
    object TaskList : Screen("task_list")
    object AddEditTask : Screen("add_edit_task")
    object Completed : Screen("completed")
    object GoogleTasks : Screen("google_tasks")
    object Backups : Screen("backups")
}

@Composable
fun TaskNavigator(
    navController: NavHostController = rememberNavController(),
    viewModel: TaskViewModel,
    onSyncCalendar: () -> Unit,
    onCalendarDiagnostics: () -> Unit,
    onOpenBrowser: (String) -> Unit,
    onSaveBackupToFile: () -> Unit,
    onImportBackupFile: () -> Unit,
    onMessage: (String) -> Unit
) {
    NavHost(
        navController = navController,
        startDestination = Screen.TaskList.route
    ) {
        composable(Screen.TaskList.route) {
            TaskListScreen(
                onAddTask = { navController.navigate(Screen.AddEditTask.route) },
                onEditTask = { taskId ->
                    navController.navigate("${Screen.AddEditTask.route}/$taskId")
                },
                onSyncCalendar = onSyncCalendar,
                onCalendarDiagnostics = onCalendarDiagnostics,
                onOpenCompleted = { navController.navigate(Screen.Completed.route) },
                onOpenSettings = { navController.navigate(Screen.Backups.route) },
                viewModel = viewModel
            )
        }
        composable(Screen.Backups.route) {
            BackupScreen(
                onNavigateBack = { navController.popBackStack() },
                onSaveToFile = onSaveBackupToFile,
                onImportFile = onImportBackupFile,
                onOpenGoogleTasks = { navController.navigate(Screen.GoogleTasks.route) },
                onMessage = onMessage,
                viewModel = viewModel
            )
        }
        composable(Screen.GoogleTasks.route) {
            GoogleTasksScreen(
                onNavigateBack = { navController.popBackStack() },
                onOpenBrowser = onOpenBrowser,
                onMessage = onMessage,
                viewModel = viewModel
            )
        }
        composable(Screen.Completed.route) {
            CompletedTasksScreen(
                onNavigateBack = { navController.popBackStack() },
                viewModel = viewModel
            )
        }
        composable(
            route = "${Screen.AddEditTask.route}/{taskId}",
            arguments = listOf(navArgument("taskId") { type = NavType.LongType })
        ) { backStackEntry ->
            val taskId = backStackEntry.arguments?.getLong("taskId")
            AddEditTaskScreen(
                taskId = taskId,
                onNavigateBack = { navController.popBackStack() },
                onSave = { input -> viewModel.saveTask(taskId, input) },
                onDelete = if (taskId != null) {
                    {
                        viewModel.deleteTask(taskId)
                        navController.popBackStack()
                    }
                } else null,
                viewModel = viewModel
            )
        }
        composable(Screen.AddEditTask.route) {
            AddEditTaskScreen(
                taskId = null,
                onNavigateBack = { navController.popBackStack() },
                onSave = { input -> viewModel.saveTask(null, input) },
                onDelete = null,
                viewModel = viewModel
            )
        }
    }
}
