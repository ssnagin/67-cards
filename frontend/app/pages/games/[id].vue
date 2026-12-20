<script setup lang="ts">
import AppIcon from '~/components/base/AppIcon.vue'
import AppHeader from '~/components/workspace/AppHeader.vue'
import GameGeneralSettings from '~/components/workspace/GameGeneralSettings.vue'
import GameEditorHeader from '~/components/workspace/game-editor/GameEditorHeader.vue'
import GameLegacyNotice from '~/components/workspace/game-editor/GameLegacyNotice.vue'
import GameStagePicker from '~/components/workspace/game-editor/GameStagePicker.vue'
import GameStageCard from '~/components/workspace/game-editor/GameStageCard.vue'
import GameStageEditor from '~/components/workspace/game-editor/GameStageEditor.vue'
import JeopardyCategoryEditor from '~/components/workspace/game-editor/stages/JeopardyCategoryEditor.vue'
import EmptyState from '~/components/ui/EmptyState.vue'
import InlineAlert from '~/components/ui/InlineAlert.vue'
import ErrorToast from '~/components/ui/ErrorToast.vue'
import auth from '~/middleware/auth/auth'
import { useGameEditor } from '~/composables/content/game-editor/useGameEditor'

definePageMeta({ middleware: auth })
useHead({ title: '67 Cards — Редактор игры' })

const {
  localMode, localGame, game, ready, stages, pending, error, listError, eventId, validationError, stageToRemove,
  collections, collectionsById, availableCollections, deckStatuses,
  loadingCollections, collectionsError, adding,
  categoryDeck, categoryPickerOpen, categorySearch, categoryCards, categoryCardErrors, categoryLoading,
  stageForm, editingStage, stageDirty, dragging, dropTarget,
  gameSettingsOpen, gameSettingsDirty, initialBalance, transitionEnabled, transitionDelay, dynamicBalance,
  renaming, title, saveStatus,
  loadCollections, toggleCollections, addCollection, addMarket, addAuction, addRoulette, addCase,
  changeCollection, saveStageSettings, resetStageForm, closeStageSettings, editStage,
  requestRemoveStage, cancelRemoveStage, removeStage,
  moveStage, startDrag, dragOver, endDrag, drop,
  moveCategory, removeCategory, addCategory, openCategoryPicker, chooseCategoryDeck,
  transfer, discardAndReload, scheduleRename, renameGame, cancelRename, toggleRename,
  showGameSettings, closeGameSettings, resetGameSettings, saveGameSettings, openLobby,
} = useGameEditor()
</script>

<template>
  <div class="min-h-dvh">
    <AppHeader />
    <ErrorToast :message="validationError" />

    <main class="mx-auto w-full max-w-5xl px-4 pb-20 pt-6 sm:px-8">
      <NuxtLink to="/games" class="icon-btn" aria-label="Вернуться к моим играм" title="Мои игры">
        <AppIcon name="arrow-left" :size="16" />
      </NuxtLink>

      <div v-if="(error && error !== validationError) || listError" class="mt-4">
        <InlineAlert tone="error" :title="localMode ? 'Ошибка локального черновика' : 'Не удалось сохранить или загрузить игру'">
          <div class="flex flex-wrap items-center gap-2">
            <span>{{ error || listError }}</span>
            <button v-if="error && !localMode" type="button" class="btn-secondary !min-h-9 !px-3 !py-1.5" :disabled="pending" @click="discardAndReload">Отбросить изменения и обновить</button>
          </div>
        </InlineAlert>
      </div>

      <p v-if="pending && !game" class="mt-8 flex items-center gap-2 text-muted" role="status">Загружаем игру…</p>

      <EmptyState
        v-if="ready && !game && !pending && !error"
        class="mt-8"
        title="Черновик игры не найден"
        text="Возможно, игра была удалена или ссылка устарела. Вернитесь к списку игр и попробуйте открыть её заново."
        icon="help"
      >
        <NuxtLink to="/games" class="btn-primary">К списку игр</NuxtLink>
      </EmptyState>

      <section v-if="game" class="mt-4" aria-labelledby="game-title">
        <!-- Шапка игры -->
        <GameEditorHeader
          v-model:title="title"
          :game-title="game.title"
          :local-mode="localMode"
          :renaming="renaming"
          :pending="pending"
          :game-settings-open="gameSettingsOpen"
          :save-status="saveStatus"
          :stage-count="stages.length"
          @title-input="scheduleRename"
          @rename="renameGame"
          @cancel-rename="cancelRename"
          @toggle-rename="toggleRename"
          @toggle-settings="showGameSettings"
          @play="openLobby"
        >
          <template #notice>
            <GameLegacyNotice
              v-if="localMode"
              :local-game="localGame"
              :pending="pending"
              :loading-collections="loadingCollections"
              @transfer="transfer"
            />
          </template>
        </GameEditorHeader>

        <!-- Общие настройки -->
        <GameGeneralSettings
          v-if="gameSettingsOpen"
          v-model:initial-balance="initialBalance"
          v-model:transition-enabled="transitionEnabled"
          v-model:transition-delay="transitionDelay"
          v-model:dynamic-balance="dynamicBalance"
          :pending="pending"
          :dirty="gameSettingsDirty"
          class="retro-panel mt-4"
          @close="closeGameSettings"
          @reset="resetGameSettings"
          @save="saveGameSettings()"
        />

        <details v-if="localMode" class="retro-panel mt-4">
          <summary class="min-h-11 cursor-pointer py-2 text-sm font-semibold">Показать исходные данные черновика</summary>
          <pre class="mt-2 whitespace-pre-wrap break-all rounded-control bg-raised p-3 text-xs">{{ JSON.stringify(localGame, null, 2) }}</pre>
        </details>

        <!-- Этапы -->
        <div class="mt-8 flex flex-wrap items-end justify-between gap-3">
          <div>
            <h2 class="heading-display mt-1 text-2xl">Этапы игры</h2>
          </div>
        </div>

        <fieldset :disabled="pending || localMode" class="mt-4 min-w-0">
          <ol class="space-y-3">
            <li class="flex items-center gap-3 rounded-control border-2 border-dashed border-divider bg-surface px-4 py-3 text-sm font-semibold text-muted">
              <span class="grid h-9 w-9 shrink-0 place-items-center rounded-lg bg-raised text-navy-600" aria-hidden="true"><AppIcon name="user" :size="16" /></span>
              <span>Лобби</span>
              <span class="text-xs font-normal" />
            </li>

            <GameStageCard
              v-for="(stage, index) in stages"
              :key="stage.id"
              :stage="stage"
              :index="index"
              :total="stages.length"
              :pending="pending"
              :stage-dirty="stageDirty"
              :dragging="dragging === stage.id"
              :drop-target="dropTarget === stage.id"
              :removing="stageToRemove?.id === stage.id"
              :editing="editingStage === stage.id"
              :collections-by-id="collectionsById"
              :deck-statuses="deckStatuses"
              @move-up="moveStage(stage.id, stages[index - 1]?.id)"
              @move-down="moveStage(stage.id, stages[index + 1]?.id)"
              @start-drag="startDrag(stage.id, $event)"
              @drag-end="endDrag"
              @drag-over="dragOver(stage.id, $event)"
              @drop="drop(stage.id, $event)"
              @edit="editStage(stage)"
              @request-remove="requestRemoveStage(stage)"
              @cancel-remove="cancelRemoveStage"
              @confirm-remove="removeStage(stage.id)"
            >
              <GameStageEditor
                v-if="editingStage === stage.id && stageForm"
                v-model:stage-form="stageForm"
                :stage="stage"
                :local-mode="localMode"
                :pending="pending"
                :stage-dirty="stageDirty"
                :collections="collections"
                :collections-by-id="collectionsById"
                :deck-statuses="deckStatuses"
                :loading-collections="loadingCollections"
                :collections-error="collectionsError"
                :error="validationError"
                :event-id="eventId"
                @change-collection="changeCollection"
                @save="saveStageSettings()"
                @reset="resetStageForm"
                @close="closeStageSettings"
                @remove="requestRemoveStage"
              >
                <template #jeopardy-extra>
                  <JeopardyCategoryEditor
                    v-if="stageForm && !stageForm.deckId"
                    v-model:category-deck="categoryDeck"
                    v-model:category-picker-open="categoryPickerOpen"
                    v-model:category-search="categorySearch"
                    :categories="stageForm.jeopardy?.categories ?? []"
                    :collections="collections"
                    :collections-by-id="collectionsById"
                    :collections-error="collectionsError"
                    :category-cards="categoryCards"
                    :category-card-errors="categoryCardErrors"
                    :category-loading="categoryLoading"
                    :loading-collections="loadingCollections"
                    @load-collections="loadCollections"
                    @move="moveCategory"
                    @add="addCategory"
                    @open-picker="openCategoryPicker"
                    @choose="chooseCategoryDeck"
                    @remove="removeCategory"
                  />
                </template>
              </GameStageEditor>
            </GameStageCard>

            <li class="flex items-center gap-3 rounded-control border-2 border-dashed border-divider bg-surface px-4 py-3 text-sm font-semibold text-muted">
              <span class="grid h-9 w-9 shrink-0 place-items-center rounded-lg bg-raised text-teal-700" aria-hidden="true"><AppIcon name="list" :size="16" /></span>
              <span>Результаты</span>
              <span class="text-xs font-normal" />
            </li>
          </ol>
        </fieldset>

        <!-- Добавление этапа -->
        <GameStagePicker
          v-if="!localMode"
          :adding="adding"
          :pending="pending"
          :stage-dirty="stageDirty"
          :loading-collections="loadingCollections"
          :collections="collections"
          :available-collections="availableCollections"
          :collections-error="collectionsError"
          :category-loading="categoryLoading"
          @toggle-collections="toggleCollections"
          @load-collections="loadCollections"
          @add-collection="addCollection"
          @add-market="addMarket"
          @add-auction="addAuction"
          @add-roulette="addRoulette"
          @add-case="addCase"
        />
      </section>
    </main>
  </div>
</template>
