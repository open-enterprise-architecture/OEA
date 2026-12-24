import{n as e}from"./rolldown-runtime-Dxh6kD9_.js";import{Jl as t,ql as n}from"./iframe-CJFuvCQ3.js";import{n as r}from"./fetch-DD5X4fAW.js";import{d as i,g as a,r as o,x as s}from"./catalogs-B8ket9cV.js";import{n as c,t as l}from"./CreateCatalogForm-DlHiXjmP.js";import{n as u,t as d}from"./Card-aoZ78oAs.js";function f(e){return r({"/api/v1/metamodel/metatypes":{body:i},"/api/v1/catalogs":e})}var p,m,h,g,_,v,y,b;function x(){return(x=e((()=>{n(),u(),c(),s(),t(),{expect:p,userEvent:m,within:h}=__STORYBOOK_MODULE_TEST__,g={title:`Screens/SCR-028 Create Catalog`,component:l,render:e=>({components:{CreateCatalogForm:l,UCard:d},setup:()=>({args:e}),template:`
      <div class="flex min-h-screen items-start justify-center bg-elevated/50 p-8">
        <UCard class="w-full max-w-lg" :ui="{ header: 'flex flex-col gap-1' }">
          <template #header>
            <h2 class="text-lg font-semibold text-highlighted">New catalog</h2>
            <p class="text-sm text-muted">Create a table view of the repository.</p>
          </template>
          <CreateCatalogForm v-bind="args" />
        </UCard>
      </div>`})},_={args:{canManage:!0,fetchFn:f({status:201,body:o})}},v={args:{canManage:!1,fetchFn:f({status:201,body:o})}},y={args:{canManage:!0,fetchFn:f(a)},play:async({canvasElement:e})=>{let t=h(e);await m.type(await t.findByLabelText(/Name/),`Application Inventory`),await m.click(t.getByRole(`button`,{name:`Create catalog`})),await p(await t.findByText(`A catalog with this name already exists`)).toBeInTheDocument()}},b=[`Default`,`Viewer`,`NameCollision`]})))()}x();export{_ as Default,y as NameCollision,v as Viewer,b as __namedExportsOrder,g as default};