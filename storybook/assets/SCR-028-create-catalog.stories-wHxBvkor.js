import{n as e}from"./rolldown-runtime-Dxh6kD9_.js";import{bc as t,xc as n}from"./iframe-BtxuXPD6.js";import{n as r}from"./fetch-DD5X4fAW.js";import{n as i,t as a}from"./CreateCatalogForm-CSU3Rkfl.js";import{d as o,g as s,r as c,x as l}from"./catalogs-B8ket9cV.js";import{n as u,t as d}from"./Card-CN03CVat.js";function f(e){return r({"/api/v1/metamodel/metatypes":{body:o},"/api/v1/catalogs":e})}var p,m,h,g,_,v,y,b;function x(){return(x=e((()=>{t(),u(),i(),l(),n(),{expect:p,userEvent:m,within:h}=__STORYBOOK_MODULE_TEST__,g={title:`Screens/SCR-028 Create Catalog`,component:a,render:e=>({components:{CreateCatalogForm:a,UCard:d},setup:()=>({args:e}),template:`
      <div class="flex min-h-screen items-start justify-center bg-elevated/50 p-8">
        <UCard class="w-full max-w-lg" :ui="{ header: 'flex flex-col gap-1' }">
          <template #header>
            <h2 class="text-lg font-semibold text-highlighted">New catalog</h2>
            <p class="text-sm text-muted">Create a table view of the repository.</p>
          </template>
          <CreateCatalogForm v-bind="args" />
        </UCard>
      </div>`})},_={args:{canManage:!0,fetchFn:f({status:201,body:c})}},v={args:{canManage:!1,fetchFn:f({status:201,body:c})}},y={args:{canManage:!0,fetchFn:f(s)},play:async({canvasElement:e})=>{let t=h(e);await m.type(await t.findByLabelText(/Name/),`Application Inventory`),await m.click(t.getByRole(`button`,{name:`Create catalog`})),await p(await t.findByText(`A catalog with this name already exists`)).toBeInTheDocument()}},b=[`Default`,`Viewer`,`NameCollision`]})))()}x();export{_ as Default,y as NameCollision,v as Viewer,b as __namedExportsOrder,g as default};